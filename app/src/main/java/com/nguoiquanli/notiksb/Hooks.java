package com.nguoiquanli.notiksb;

import android.app.Application;
import android.content.Context;
import android.content.ContentValues;
import android.database.ContentObserver;
import android.database.Cursor;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Restrict user dismissal in System UI. */
public final class Hooks extends XposedModule {
    private static final String TAG = "Notik";
    private final Object lock = new Object();
    private final AtomicBoolean installed = new AtomicBoolean();
    private final AtomicBoolean startReported = new AtomicBoolean();
    private final Handler heartbeatHandler = new Handler(Looper.getMainLooper());
    private final Runnable heartbeat = new Runnable() {
        @Override public void run() {
            Context c=context;
            if(c==null || !"com.android.systemui".equals(c.getPackageName()))return;
            try {ContentValues signal=new ContentValues();signal.put("heartbeat",true);
                c.getContentResolver().insert(RuleStore.STATUS_URI,signal);
            }catch(Throwable error){Log.w(TAG,"System UI heartbeat",error);}
            heartbeatHandler.postDelayed(this,5000);
        }
    };
    private volatile Context context;
    private volatile Set<Rule> rules = Collections.emptySet();
    private volatile Set<Rule> expandRules = Collections.emptySet();
    private volatile boolean dirty = true;
    private volatile boolean expandDirty = true;
    private volatile boolean observing;
    private volatile long retryAt;
    private final Map<View, Boolean> changedExpandFlags = Collections.synchronizedMap(new WeakHashMap<>());

    @Override public void onPackageReady(PackageReadyParam param) {
        String pkg = param.getPackageName();
        if ("com.android.systemui".equals(pkg) && installed.compareAndSet(false, true))
            { installSystemUi(param.getClassLoader());
              StatusBarHeightHooks.install(this,param.getClassLoader(),true,()->context);
              StatusBarHooks statusBar = new StatusBarHooks(this);
              statusBar.install(param.getClassLoader());
              new ProgressHooks(this).install(param.getClassLoader());
              new NetworkSpeedHooks(this,statusBar).install(param.getClassLoader()); }
    }

    private void installSystemUi(ClassLoader loader) {
        try {
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            hook(attach).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (context == null && chain.getThisObject() instanceof Application
                                && "com.android.systemui".equals(
                                ((Application) chain.getThisObject()).getPackageName())) {
                            context = (Context) chain.getArg(0);
                            observe();
                            announceStart();
                        }
                        return result;
                    });
            Method current = Class.forName("android.app.ActivityThread")
                    .getDeclaredMethod("currentApplication");
            current.setAccessible(true);
            Object app = current.invoke(null);
            if (app instanceof Application
                    && "com.android.systemui".equals(((Application) app).getPackageName())) {
                context = (Application) app;
                observe();
                announceStart();
            }
        } catch (Throwable error) { Log.e(TAG, "System UI context", error); }
        hookSbn("isNonDismissable", true);
        hookSbn("isClearable", false);
        hookClearAll(loader);
        try {
            Class<?> entry = Class.forName(
                    "com.android.systemui.statusbar.notification.collection.NotificationEntry", false, loader);
            for (Method method : entry.getDeclaredMethods()) {
                if ((!method.getName().equals("isDismissableForState")
                        && !method.getName().equals("isDismissable"))
                        || method.getReturnType() != boolean.class) continue;
                method.setAccessible(true);
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            try {
                                StatusBarNotification sbn = sbnOfEntry(chain.getThisObject());
                                if (matches(sbn)) return false;
                            } catch (Throwable error) { Log.e(TAG, "notification entry", error); }
                            return chain.proceed();
                        });
            }
        } catch (Throwable error) { Log.e(TAG, "notification entry hook", error); }
        hookExpansion(loader);
    }

    private void hookClearAll(ClassLoader loader) {
        try {
            Class<?> collection=Class.forName(
                    "com.android.systemui.statusbar.notification.collection.NotifCollection",false,loader);
            Class<?> entryClass=Class.forName(
                    "com.android.systemui.statusbar.notification.collection.NotificationEntry",false,loader);
            Class<?> statsClass=Class.forName(
                    "com.android.systemui.statusbar.notification.collection.notifcollection.DismissedByUserStats",false,loader);
            Class<?> itemClass=Class.forName(
                    "com.android.systemui.statusbar.notification.collection.EntryWithDismissStats",false,loader);
            Class<?> visibilityClass=Class.forName(
                    "com.android.internal.statusbar.NotificationVisibility",false,loader);
            Method dismiss=collection.getDeclaredMethod("dismissNotifications",java.util.List.class);
            Method clearable=entryClass.getDeclaredMethod("isClearable");
            Method visibility=visibilityClass.getDeclaredMethod("obtain",
                    String.class,int.class,int.class,boolean.class);
            Constructor<?> stats=statsClass.getDeclaredConstructor(int.class,int.class,visibilityClass);
            Constructor<?> itemConstructor=itemClass.getDeclaredConstructor(
                    entryClass,statsClass,String.class,int.class);
            dismiss.setAccessible(true);clearable.setAccessible(true);
            visibility.setAccessible(true);stats.setAccessible(true);itemConstructor.setAccessible(true);
            for(Method method:collection.getDeclaredMethods()){
                if(!method.getName().equals("dismissAllNotifications")
                        ||method.getReturnType()!=void.class
                        ||method.getParameterCount()<1
                        ||method.getParameterTypes()[0]!=int.class)continue;
                method.setAccessible(true);
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain->{
                            Object owner=chain.getThisObject();
                            java.util.Map<?,?> entries;
                            try {entries=(java.util.Map<?,?>)readField(owner,"mNotificationSet");}
                            catch(Throwable error){Log.w(TAG,"clear-all collection unavailable",error);return chain.proceed();}
                            java.util.List<Object> snapshot=new ArrayList<>(entries.values());
                            java.util.Set<String> protectedGroups=new HashSet<>();
                            boolean hasPinned=false;
                            for(Object entry:snapshot)try{
                                StatusBarNotification sbn=sbnOfEntry(entry);
                                if(sbn!=null && matches(sbn)){
                                    hasPinned=true;protectedGroups.add(sbn.getGroupKey());
                                }
                            }catch(Throwable error){Log.w(TAG,"clear-all entry unavailable",error);}
                            if(!hasPinned)return chain.proceed();
                            java.util.List<Object> toDismiss=new ArrayList<>();
                            for(Object entry:snapshot)try{
                                StatusBarNotification sbn=sbnOfEntry(entry);
                                // The collection also contains visible work-profile and
                                // Secure Folder entries, whose userId differs from the owner.
                                if(sbn==null || matches(sbn) || !Boolean.TRUE.equals(clearable.invoke(entry))
                                        || protectedGroups.contains(sbn.getGroupKey()))continue;
                                Object shown=visibility.invoke(null,sbn.getKey(),0,snapshot.size(),true);
                                Object dismissal=stats.newInstance(3,0,shown);
                                toDismiss.add(itemConstructor.newInstance(
                                        entry,dismissal,sbn.getKey(),entry.hashCode()));
                            }catch(Throwable error){Log.w(TAG,"clear-all item skipped",error);}
                            if(!toDismiss.isEmpty())try{dismiss.invoke(owner,toDismiss);}
                            catch(Throwable error){Log.w(TAG,"clear-all batch failed",error);}
                            return null;
                        });
            }
        }catch(Throwable error){Log.w(TAG,"System UI clear-all hook unavailable",error);}
    }

    private void announceStart() {
        Context c = context;
        if (c == null || startReported.get()) return;
        heartbeatHandler.removeCallbacks(heartbeat);
        heartbeatHandler.post(heartbeat);
        try {
            c.getContentResolver().insert(RuleStore.STATUS_URI, new ContentValues());
            startReported.set(true);
        } catch (Throwable error) { Log.e(TAG, "System UI start report", error); }
    }

    private void hookExpansion(ClassLoader loader) {
        try {
            Class<?> row = Class.forName(
                    "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
                    false, loader);
            int installedHooks = 0;
            for (Method method : row.getDeclaredMethods()) {
                try {
                String name = method.getName();
                Class<?>[] args = method.getParameterTypes();
                if (name.equals("isExpanded") && method.getReturnType() == boolean.class
                        && args.length == 1 && args[0] == boolean.class) {
                    method.setAccessible(true);
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object original = chain.proceed();
                                try {
                                    Object target = chain.getThisObject();
                                    if (!shouldExpand(target)) return original;
                                    if (Boolean.TRUE.equals(invoke(target, "shouldShowPublic")))
                                        return original;
                                    if (isOnKeyguard(target)
                                            && !Boolean.TRUE.equals(chain.getArg(0)))
                                        return original;
                                    if (Boolean.TRUE.equals(readField(
                                            target, "mHasUserChangedExpansion"))) return original;
                                    prepareRow(target);
                                    return true;
                                } catch (Throwable error) {
                                    Log.e(TAG, "isExpanded", error);
                                    return original;
                                }
                            });
                    installedHooks++;
                }
                } catch (Throwable error) { Log.e(TAG, "expand method " + method.getName(), error); }
            }
        } catch (Throwable error) { Log.e(TAG, "expand hook", error); }
    }

    private boolean shouldExpand(Object row) {
        return selected(row);
    }

    private boolean selected(Object row) {
        try {
            StatusBarNotification sbn = sbnOfRow(row);
            if (sbn == null || sbn.getNotification() == null || context == null) return false;
            if (expandDirty && SystemClock.elapsedRealtime() >= retryAt) reloadExpand();
            for (Rule rule : expandRules) if (rule.matches(sbn)) return true;
        } catch (Throwable error) { Log.e(TAG, "expand match", error); }
        return false;
    }

    private static StatusBarNotification sbnOfRow(Object row) throws ReflectiveOperationException {
        Object entry = readField(row, "mEntry");
        return entry == null ? null : sbnOfEntry(entry);
    }

    private static StatusBarNotification sbnOfEntry(Object entry)
            throws ReflectiveOperationException {
        Object value = readField(entry, "mSbn");
        return value instanceof StatusBarNotification ? (StatusBarNotification) value : null;
    }

    private boolean isOnKeyguard(Object row) {
        try {
            return Boolean.TRUE.equals(readField(row, "mOnKeyguard"));
        } catch (Throwable error) { Log.e(TAG, "keyguard state", error); return false; }
    }

    private void prepareRow(Object row) {
        try {
            Field flag = findField(row, "mEnableNonGroupedNotificationExpand");
            if (flag != null && !flag.getBoolean(row)) {
                changedExpandFlags.put((View) row, true);
                flag.setBoolean(row, true);
            }
        } catch (Throwable error) { Log.e(TAG, "prepare expansion", error); }
    }

    private static Field findField(Object owner, String name) {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) { }
        }
        return null;
    }

    private static Object readField(Object owner, String name) throws ReflectiveOperationException {
        Field field = findField(owner, name);
        if (field == null) throw new NoSuchFieldException(name);
        return field.get(owner);
    }

    private void hookSbn(String name, boolean value) {
        try {
            Method method = StatusBarNotification.class.getDeclaredMethod(name);
            method.setAccessible(true);
            hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        try {
                            if (matches((StatusBarNotification) chain.getThisObject())) return value;
                        } catch (Throwable error) { Log.e(TAG, name, error); }
                        return chain.proceed();
                    });
        } catch (Throwable error) { Log.e(TAG, name + " hook", error); }
    }

    private void observe() {
        Context c = context;
        if (c == null || observing) return;
        synchronized (lock) {
            if (observing) return;
            try {
                c.getContentResolver().registerContentObserver(RuleStore.URI, false,
                        new ContentObserver(new Handler(Looper.getMainLooper())) {
                    @Override public void onChange(boolean selfChange) { dirty = true; }
                });
                c.getContentResolver().registerContentObserver(RuleStore.EXPAND_URI, false,
                        new ContentObserver(new Handler(Looper.getMainLooper())) {
                    @Override public void onChange(boolean selfChange) {
                        expandDirty = true;
                        synchronized (changedExpandFlags) {
                            java.util.Iterator<View> it = changedExpandFlags.keySet().iterator();
                            while (it.hasNext()) {
                                View view = it.next();
                                if (view == null || selected(view)) continue;
                                it.remove();
                                try {
                                    Field flag = findField(view, "mEnableNonGroupedNotificationExpand");
                                    if (flag != null) flag.setBoolean(view, false);
                                } catch (Throwable error) {
                                    Log.e(TAG, "restore expand flag", error);
                                }
                            }
                        }
                    }
                });
                observing = true;
            } catch (Throwable error) { Log.e(TAG, "observer", error); }
        }
    }

    private boolean matches(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null || context == null) return false;
        if (dirty && SystemClock.elapsedRealtime() >= retryAt) reload();
        for (Rule rule : rules) if (rule.matches(sbn)) return true;
        return false;
    }

    private void reload() {
        synchronized (lock) {
            if (!dirty || SystemClock.elapsedRealtime() < retryAt) return;
            try (Cursor cursor = context.getContentResolver().query(RuleStore.URI, null, null, null, null)) {
                if (cursor == null) throw new IllegalStateException("rules unavailable");
                Set<Rule> selected = new HashSet<>();
                while (cursor.moveToNext()) selected.add(new Rule(cursor.getInt(0),
                        cursor.getString(1), cursor.getInt(2), cursor.getInt(3),
                        cursor.getString(4), cursor.getString(5)));
                rules = Collections.unmodifiableSet(selected);
                dirty = false;
                retryAt = 0;
            } catch (Throwable error) {
                retryAt = SystemClock.elapsedRealtime() + 5000;
                Log.e(TAG, "rules", error);
            }
        }
    }

    private void reloadExpand() {
        synchronized (lock) {
            if (!expandDirty || SystemClock.elapsedRealtime() < retryAt) return;
            try (Cursor cursor = context.getContentResolver().query(
                    RuleStore.EXPAND_URI, null, null, null, null)) {
                if (cursor == null) throw new IllegalStateException("expand rules unavailable");
                Set<Rule> selected = new HashSet<>();
                while (cursor.moveToNext()) selected.add(new Rule(cursor.getInt(0),
                        cursor.getString(1), cursor.getInt(2), cursor.getInt(3),
                        cursor.getString(4), cursor.getString(5)));
                expandRules = Collections.unmodifiableSet(selected);
                expandDirty = false;
                retryAt = 0;
            } catch (Throwable error) {
                retryAt = SystemClock.elapsedRealtime() + 5000;
                Log.e(TAG, "expand rules", error);
            }
        }
    }

    private static Object invoke(Object owner, String name) throws ReflectiveOperationException {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Method method = type.getDeclaredMethod(name);
                method.setAccessible(true);
                return method.invoke(owner);
            } catch (NoSuchMethodException ignored) { }
        }
        throw new NoSuchMethodException(name);
    }
}

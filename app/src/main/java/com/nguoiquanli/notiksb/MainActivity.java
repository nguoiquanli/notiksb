package com.nguoiquanli.notiksb;

import android.app.Activity;
import androidx.appcompat.app.AppCompatDelegate;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;
import android.content.Intent;
import android.content.Context;
import android.database.ContentObserver;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.MotionEvent;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.OvershootInterpolator;
import android.animation.TimeInterpolator;
import android.view.HapticFeedbackConstants;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.CheckBox;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputLayout;
import android.widget.EditText;
import android.text.InputType;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ArrayAdapter;
import android.util.Base64;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.nio.charset.StandardCharsets;
import java.io.InputStream;
import java.io.OutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

public final class MainActivity extends androidx.appcompat.app.AppCompatActivity {
    private static final int ALL = Rule.CHANNEL | Rule.ID | Rule.TAG;
    private static final String MODULE_GITHUB_URL="https://github.com/nguoiquanli/notiksb";
    private static MainActivity visible;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable update = this::loadNotifications;
    private final ContentObserver systemUiObserver = new ContentObserver(handler) {
        @Override public void onChange(boolean selfChange) { reconcileRestartPrompt();checkScopeResponse(); }
    };
    private int background, surface, primary, secondary, accent, border, iconSurface;
    private LinearLayout content;
    private LinearLayout headerArea;
    private ScrollView scroll;
    private android.window.OnBackAnimationCallback predictiveBack;
    private int statusPage;
    private boolean imeVisible;
    private int keyboardTop=Integer.MAX_VALUE;
    private final java.util.concurrent.ExecutorService notificationsWorker=
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private NotificationData notificationData;
    private int notificationGeneration;
    private LinearLayout navigation;
    private LinearLayout restartArea;
    private Boolean navigationTargetVisible;
    private android.animation.ValueAnimator navigationHeightAnimator;
    private boolean notificationTab;
    private boolean appSettings;
    private boolean scopeActive;
    private final Runnable scopePoll = new Runnable(){@Override public void run(){
        checkScopeResponse();if(visible==MainActivity.this)handler.postDelayed(this,5000);
    }};
    private String bottomNotice;
    private long noticeUntil;
    private static final int CREATE_BACKUP=401, OPEN_BACKUP=402;
    private static final TimeInterpolator EXPRESSIVE_SPRING = fraction -> {
        double x=Math.exp(-7.0*fraction)*Math.cos(11.0*fraction);
        return (float)(1.0-x);
    };
    private final Map<String, Boolean> groupOpen = new HashMap<>();
    private final Set<Rule> expandedItems = new java.util.HashSet<>();

    static void requestRefresh() {
        MainActivity activity = visible;
        if (activity != null) activity.runOnUiThread(() -> {
            if (!activity.notificationTab) return;
            activity.handler.removeCallbacks(activity.update);
            activity.handler.postDelayed(activity.update, 250);
        });
    }

    @Override public void onCreate(Bundle state) {
        applyTheme();
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        DynamicColors.applyToActivityIfAvailable(this);
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        background=themeColor(com.google.android.material.R.attr.colorSurfaceContainerLow, dark?0xFF1D1B20:0xFFF7F2F8);
        surface=themeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, dark?0xFF2B2930:0xFFFFFFFF);
        primary=themeColor(com.google.android.material.R.attr.colorOnSurface, dark?0xFFE6E0E9:0xFF1D1B20);
        secondary=themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, dark?0xFFCAC4D0:0xFF49454F);
        border=themeColor(com.google.android.material.R.attr.colorOutlineVariant, dark?0xFF49454F:0xFFE7E0EC);
        iconSurface=themeColor(com.google.android.material.R.attr.colorSecondaryContainer, dark?0xFF4A4458:0xFFE8DEF8);
        accent=themeColor(androidx.appcompat.R.attr.colorPrimary, dark?0xFFD0BCFF:0xFF6750A4);
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        getWindow().setNavigationBarContrastEnforced(false);
        getWindow().getDecorView().setBackgroundColor(background);
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(background);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            boolean now=insets.isVisible(android.view.WindowInsets.Type.ime());
            int imeHeight=now?insets.getInsets(android.view.WindowInsets.Type.ime()).bottom:0;
            keyboardTop=now?getWindowManager().getCurrentWindowMetrics().getBounds().bottom-imeHeight
                    :Integer.MAX_VALUE;
            if(content!=null && content.getPaddingBottom()!=dp(25)+imeHeight)
                content.setPadding(dp(18),dp(15),dp(18),dp(25)+imeHeight);
            if(imeVisible && !now && getCurrentFocus() instanceof EditText)
                getCurrentFocus().clearFocus();
            imeVisible=now;
            if(now && getCurrentFocus() instanceof EditText){
                EditText focused=(EditText)getCurrentFocus();
                scroll.post(()->ensureFieldVisible(focused));
                handler.postDelayed(()->ensureFieldVisible(focused),220);
            }
            return view.onApplyWindowInsets(insets);
        });
        LinearLayout page=column();
        root.addView(page,new android.widget.FrameLayout.LayoutParams(-1,-1));
        headerArea=column();
        headerArea.setPadding(dp(18),dp(30),dp(18),0);
        page.addView(headerArea,new LinearLayout.LayoutParams(-1,-2));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(background);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(15), dp(18), dp(25));
        scroll.addView(content);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout floatingFooter=column();
        floatingFooter.setBackgroundColor(Color.TRANSPARENT);
        floatingFooter.setClipChildren(false);
        floatingFooter.setClipToPadding(false);
        android.widget.FrameLayout.LayoutParams footerParams=
                new android.widget.FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);
        root.addView(floatingFooter,footerParams);
        floatingFooter.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or_,ob)->{
            int bottom=b-t;
            if(scroll.getPaddingBottom()!=bottom){
                scroll.setPadding(0,0,0,bottom);
                scroll.setClipToPadding(false);
            }
        });
        restartArea = column();
        restartArea.setBackgroundColor(Color.TRANSPARENT);
        restartArea.setClipChildren(false);
        restartArea.setClipToPadding(false);
        floatingFooter.addView(restartArea, new LinearLayout.LayoutParams(-1, -2));
        navigation = row();
        navigation.setPadding(dp(12), dp(9), dp(12), dp(9));
        navigation.setBackground(shape(surface,28,0));
        floatingFooter.addView(navigation, new LinearLayout.LayoutParams(-1, dp(72)));
        // Activity decor already fits system windows. Adding those insets a second time
        // shifts the entire page and the navigation rail on Samsung devices.
        setContentView(root);
        if(state!=null){appSettings=state.getBoolean("appSettings");
            notificationTab=state.getBoolean("notificationTab");statusPage=state.getInt("statusPage");}
        migrateClockSettings();
        migrateOldRules();
        android.content.SharedPreferences prefs = restartPrefs();
        if(!prefs.contains("restart_baseline"))
            prefs.edit().putString("restart_baseline",StatusConfig.restartSignature(this)).apply();
        if (prefs.getInt("expand_engine_version", 0) < 9) {
            prefs.edit().putInt("expand_engine_version", 9)
                    .putLong("restart_requested_generation",
                            prefs.getLong("systemui_generation", 0))
                    .putBoolean("restart_pending", !RuleStore.load(this, true).isEmpty()).apply();
        }
        requestRestartAfterInstallOrUpdate(prefs);
        getContentResolver().registerContentObserver(
                RuleStore.STATUS_URI, false, systemUiObserver);
        reconcileRestartPrompt();
        renderRestartPrompt();
    }
    private android.content.SharedPreferences uiPrefs(){
        return createDeviceProtectedStorageContext().getSharedPreferences("notik_ui",MODE_PRIVATE);
    }
    private void applyTheme(){
        String mode=uiPrefs().getString("theme","system");
        AppCompatDelegate.setDefaultNightMode("light".equals(mode)?AppCompatDelegate.MODE_NIGHT_NO:
                "dark".equals(mode)?AppCompatDelegate.MODE_NIGHT_YES:AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = this;
        reconcileRestartPrompt();
        checkScopeResponse();
        ActiveListener.refreshProgressState();
        handler.removeCallbacks(scopePoll);handler.postDelayed(scopePoll,5000);
        render();
        if(notificationTab && notificationData!=null)loadNotifications();
    }
    @Override protected void onPause() {
        if (visible == this) visible = null;
        handler.removeCallbacks(update);
        handler.removeCallbacks(scopePoll);
        updatePredictiveBack(false);
        super.onPause();
    }
    @Override protected void onDestroy() {
        getContentResolver().unregisterContentObserver(systemUiObserver);
        notificationsWorker.shutdownNow();
        super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        state.putBoolean("appSettings",appSettings);state.putBoolean("notificationTab",notificationTab);
        state.putInt("statusPage",statusPage);super.onSaveInstanceState(state);
    }
    @Override public void onBackPressed() {
        if(navigateBack())return;
        super.onBackPressed();
    }
    private boolean navigateBack(){
        if(appSettings){appSettings=false;render();animatePage(false);return true;}
        if(!notificationTab && statusPage!=0){
            statusPage=statusPage==12?10:statusPage>=9?2:statusPage>=5?3:0;
            render();animatePage(false);return true;
        }
        return false;
    }
    private void updatePredictiveBack(boolean subpage){
        if(subpage && predictiveBack==null){
            predictiveBack=new android.window.OnBackAnimationCallback(){
                @Override public void onBackStarted(android.window.BackEvent event){backProgress(event);}
                @Override public void onBackProgressed(android.window.BackEvent event){backProgress(event);}
                @Override public void onBackCancelled(){animateBackReset();}
                @Override public void onBackInvoked(){resetBackMotion();navigateBack();}
            };
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,predictiveBack);
        }else if(!subpage && predictiveBack!=null){
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(predictiveBack);
            predictiveBack=null;
            resetBackMotion();
        }
    }
    private void backProgress(android.window.BackEvent event){
        float progress=Math.max(0f,Math.min(1f,event.getProgress()));
        float direction=event.getSwipeEdge()==android.window.BackEvent.EDGE_RIGHT?-1f:1f;
        for(View view:new View[]{headerArea,scroll}){
            view.animate().cancel();
            view.setTranslationX(direction*dp(40)*progress);
            view.setScaleX(1f-0.045f*progress);
            view.setScaleY(1f-0.045f*progress);
            view.setAlpha(1f-0.2f*progress);
        }
    }
    private void animateBackReset(){
        for(View view:new View[]{headerArea,scroll})
            view.animate().translationX(0f).scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(220).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    private void resetBackMotion(){
        for(View view:new View[]{headerArea,scroll}){
            view.animate().cancel();view.setTranslationX(0f);
            view.setScaleX(1f);view.setScaleY(1f);view.setAlpha(1f);
        }
    }
    private void animatePage(boolean forward){
        float offset=dp(forward?28:-28);
        for(View view:new View[]{headerArea,scroll}){
            view.animate().cancel();view.setTranslationX(offset);view.setAlpha(0.25f);
            view.animate().translationX(0f).alpha(1f).setDuration(320)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.2f,0f,0f,1f)).start();
        }
    }

    private void migrateOldRules() {
        android.content.SharedPreferences prefs = StatusConfig.prefs(this);
        if (prefs.getBoolean("old_rules_migrated",false)) return;
        String base = "content://com.nguoiquanli.notik.rules/";
        for (boolean expanded : new boolean[]{false,true}) {
            try (android.database.Cursor cursor = getContentResolver().query(
                    android.net.Uri.parse(base + (expanded ? "expanded" : "selected")),
                    null,null,null,null)) {
                if(cursor==null)continue;
                Set<Rule> rules=RuleStore.load(this,expanded);
                while(cursor.moveToNext())rules.add(new Rule(cursor.getInt(0),cursor.getString(1),
                        cursor.getInt(2),cursor.getInt(3),cursor.getString(4),cursor.getString(5)));
                RuleStore.save(this,rules,expanded);
            } catch (Exception ignored) { }
        }
        prefs.edit().putBoolean("old_rules_migrated",true).apply();
    }
    private void migrateClockSettings() {
        android.content.SharedPreferences prefs=StatusConfig.prefs(this);
        if(prefs.contains(StatusConfig.CLOCK_MODE))return;
        String old=prefs.getString(StatusConfig.FORMAT,null);
        if(old==null)return;
        prefs.edit().putString(StatusConfig.CLOCK_MODE,"custom")
                .putString(StatusConfig.CLOCK_CUSTOM,old).apply();
    }

    private void render() {
        if (isFinishing()) return;
        headerArea.removeAllViews();
        content.removeAllViews();
        setNavigationVisible(!appSettings && statusPage==0);
        restartArea.setVisibility(appSettings?View.GONE:View.VISIBLE);
        if(!appSettings && statusPage==0)renderNavigation();
        renderRestartPrompt();
        if(appSettings){renderAppSettings();return;}
        if(notificationTab && !scopeActive) {
            pageHeader("Thông báo",false,null,true);
            TextView hint=text("Cấp phạm vi System UI trong LSPosed để sử dụng thông báo.",15,secondary,false);
            hint.setPadding(dp(12),dp(26),dp(12),dp(26));content.addView(hint);return;
        }
        if(!notificationTab && !scopeActive && statusPage!=3 && !(statusPage>=5 && statusPage<=8))statusPage=0;
        if (!notificationTab) {
            if(statusPage==4)renderNetworkSettings();
            else if(statusPage>=3 && statusPage<=8)renderProgressSettings();
            else renderStatusBar();return;
        }

        pageHeader("Thông báo",false,null,true);

        NotificationData data=notificationData;
        if(data==null) {
            TextView loading=text("Đang tải thông báo…",14,secondary,false);
            loading.setGravity(Gravity.CENTER);
            loading.setPadding(dp(12),dp(30),dp(12),dp(30));
            content.addView(loading,new LinearLayout.LayoutParams(-1,0,1));
            loadNotifications();
            return;
        }
        Set<Rule> pinned=data.pinned,expanded=data.expanded;
        LinearLayout headings=row();headings.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        headings.setPadding(0,0,dp(12),0);
        addColumnHeading(headings,"Mở rộng",expanded.size(),100);
        addColumnHeading(headings,"Ghim",pinned.size(),80);
        headerArea.addView(headings);
        if(!data.listenerConnected) {
            LinearLayout card=column();card.setPadding(dp(18),dp(17),dp(18),dp(17));
            card.setBackground(shape(surface,18,border));
            card.addView(text("Cần quyền truy cập thông báo",17,primary,true));
            TextView grant=text("Mở cài đặt quyền  →",15,accent,true);
            grant.setPadding(0,dp(12),0,0);grant.setOnClickListener(v->startActivity(
                    new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
            card.addView(grant);content.addView(card);
        }
        if(data.error!=null)content.addView(text("Chưa đọc được thông báo: "+data.error,13,secondary,false));
        Map<Rule,Item> items=data.items;
        Map<String, List<Item>> groups = new HashMap<>();
        for (Item item : items.values())
            groups.computeIfAbsent(item.rule.pkg, unused -> new ArrayList<>()).add(item);
        Collator collator = Collator.getInstance(Locale.forLanguageTag(displayLanguage()));
        List<String> packages = new ArrayList<>(groups.keySet());
        packages.sort((a, b) -> {
            int result = collator.compare(displayName(a, groups.get(a)),
                    displayName(b, groups.get(b)));
            return result != 0 ? result : a.compareTo(b);
        });
        if (packages.isEmpty()) {
            TextView empty = text("Chưa có thông báo để hiển thị.\nDanh sách tự cập nhật khi có thông báo mới.",
                    15, secondary, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(18), dp(42), dp(18), dp(42));
            empty.setBackground(shape(surface, 18, border));
            content.addView(empty);
        }
        for (String pkg : packages) {
            List<Item> group = groups.get(pkg);
            group.sort(Comparator.comparingLong((Item item) -> item.snapshot.postedAt).reversed());
            addGroup(pkg, group, pinned, expanded);
        }
    }
    private void refreshNotifications() {
        loadNotifications();
    }

    private static final class NotificationData {
        final Set<Rule> pinned,expanded;
        final Map<Rule,Item> items;
        final boolean listenerConnected;
        final String error;
        NotificationData(Set<Rule> pinned,Set<Rule> expanded,Map<Rule,Item> items,
                boolean connected,String error) {
            this.pinned=pinned;this.expanded=expanded;this.items=items;
            this.listenerConnected=connected;this.error=error;
        }
    }
    private void loadNotifications() {
        final int generation=++notificationGeneration;
        notificationsWorker.execute(()->{
            Set<Rule> pinned=RuleStore.load(this),expanded=RuleStore.load(this,true);
            Map<Rule,Item> items=new HashMap<>();
            ActiveListener listener=ActiveListener.instance;
            String error=null;
            if(listener!=null)try {
                StatusBarNotification[] current=listener.getActiveNotifications();
                if(current!=null)for(StatusBarNotification sbn:current) {
                    if(sbn==null || sbn.getNotification()==null)continue;
                    Rule rule=Rule.from(sbn,ALL);
                    PinnedSnapshot snapshot=PinnedSnapshot.capture(this,sbn);
                    items.put(rule,new Item(rule,sbn,snapshot));
                    if(pinned.contains(rule)||expanded.contains(rule))PinnedSnapshot.save(this,rule,snapshot);
                }
            } catch(Exception exception) {error=exception.getMessage();}
            Set<Rule> saved=new java.util.HashSet<>(pinned);saved.addAll(expanded);
            for(Rule rule:saved)if(!items.containsKey(rule)) {
                PinnedSnapshot snapshot=PinnedSnapshot.load(this,rule);
                if(snapshot==null)snapshot=new PinnedSnapshot(appName(rule.pkg),
                        "Thông báo đã chọn","",null,0);
                items.put(rule,new Item(rule,null,snapshot));
            }
            NotificationData result=new NotificationData(pinned,expanded,items,listener!=null,error);
            handler.post(()->{
                if(isFinishing()||(!notificationTab && statusPage!=3)||generation!=notificationGeneration)return;
                if(sameNotifications(notificationData,result)){
                    notificationData=result;
                    return;
                }
                notificationData=result;render();
            });
        });
    }
    private static boolean sameNotifications(NotificationData a,NotificationData b) {
        if(a==null || a.listenerConnected!=b.listenerConnected
                || !java.util.Objects.equals(a.error,b.error)
                || !a.pinned.equals(b.pinned)||!a.expanded.equals(b.expanded)
                || !a.items.keySet().equals(b.items.keySet()))return false;
        for(Rule rule:a.items.keySet()) {
            Item x=a.items.get(rule),y=b.items.get(rule);
            if((x.active==null)!=(y.active==null)
                    || x.snapshot.postedAt!=y.snapshot.postedAt
                    || !x.snapshot.title.equals(y.snapshot.title)
                    || !x.snapshot.body.equals(y.snapshot.body)
                    || !java.util.Objects.equals(x.snapshot.icon,y.snapshot.icon))return false;
        }
        return true;
    }
    private void renderNavigation() {
        navigation.removeAllViews();
        addTab("notik_status", "Thanh trạng thái", false);
        addTab("notik_bell", "Thông báo", true);
    }
    private void setNavigationVisible(boolean show) {
        int fullHeight=dp(72);
        if(navigationTargetVisible==null){
            navigationTargetVisible=show;
            navigation.setVisibility(show?View.VISIBLE:View.GONE);
            navigation.getLayoutParams().height=show?fullHeight:0;
            return;
        }
        if(navigationTargetVisible==show)return;
        navigationTargetVisible=show;
        navigation.animate().cancel();
        if(navigationHeightAnimator!=null)navigationHeightAnimator.cancel();
        int current=navigation.getLayoutParams().height;
        navigationHeightAnimator=android.animation.ValueAnimator.ofInt(current,show?fullHeight:0);
        navigationHeightAnimator.setDuration(show?280:240);
        navigationHeightAnimator.setInterpolator(new android.view.animation.PathInterpolator(
                show?0.2f:0.4f,0f,show?0f:1f,1f));
        navigationHeightAnimator.addUpdateListener(value->{
            android.view.ViewGroup.LayoutParams params=navigation.getLayoutParams();
            params.height=(Integer)value.getAnimatedValue();
            navigation.setLayoutParams(params);
        });
        navigationHeightAnimator.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator animation){
                if(!Boolean.TRUE.equals(navigationTargetVisible))navigation.setVisibility(View.GONE);
            }
        });
        if(show){
            if(navigation.getVisibility()!=View.VISIBLE){
                navigation.setTranslationY(fullHeight);navigation.setAlpha(0f);
                navigation.setVisibility(View.VISIBLE);
            }
            navigation.animate().translationY(0f).alpha(1f).setDuration(280)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.2f,0f,0f,1f)).start();
        }else{
            navigation.animate().translationY(fullHeight).alpha(0f).setDuration(240)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.4f,0f,1f,1f)).start();
        }
        navigationHeightAnimator.start();
    }

    private void addTab(String icon, String label, boolean notification) {
        boolean selected = notificationTab == notification;
        LinearLayout tab = column();
        tab.setGravity(Gravity.CENTER);
        tab.setBackground(ripple(20));
        ImageView indicator=new ImageView(this);
        indicator.setImageResource(getResources().getIdentifier(icon,"drawable",getPackageName()));
        indicator.setColorFilter(selected?accent:secondary);
        indicator.setPadding(dp(23),dp(5),dp(23),dp(5));
        if(selected)indicator.setBackground(shape(iconSurface,20,0));
        tab.addView(indicator,new LinearLayout.LayoutParams(dp(72),dp(35)));
        TextView title=text(label,13,selected?accent:secondary,selected);
        title.setGravity(Gravity.CENTER);
        tab.addView(title);
        tab.setContentDescription(t(label));
        tab.setSelected(selected);
        if(notification && !scopeActive)tab.setAlpha(0.38f);
        tab.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if(notification && !scopeActive){showBottomNotice("Cấp phạm vi System UI trong LSPosed rồi khởi động lại System UI.");return;}
            if (notificationTab != notification) {
                notificationTab = notification;statusPage=0;render();animatePage(notification);
            }
            else if(!notification && statusPage!=0){statusPage=0;render();animatePage(false);}
        });
        navigation.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
    }
    private void checkScopeResponse(){
        boolean active=RuleStore.isSystemUiActive(this);
        if(active!=scopeActive){scopeActive=active;if(visible==this)render();}
    }
    private void showBottomNotice(String message){
        bottomNotice=message;noticeUntil=android.os.SystemClock.uptimeMillis()+5000;
        renderRestartPrompt();
        handler.postDelayed(()->{if(android.os.SystemClock.uptimeMillis()>=noticeUntil){bottomNotice=null;renderRestartPrompt();}},5100);
    }
    private void renderProgressSettings() {
        if(statusPage==8 && notificationData==null)loadNotifications();
        String title=statusPage==5?"Kiểu hiển thị":statusPage==6?"Nguồn tiến trình":
                statusPage==7?"Màu sắc":statusPage==8?"Theo ứng dụng":"Thanh tiến trình";
        pageHeader(title,true,()->{statusPage=statusPage==3?0:3;render();},false);
        android.content.SharedPreferences prefs=StatusConfig.prefs(this);
        if(statusPage==3) {
            option("Bật thanh tiến trình","progress_enabled",false);
            if(!prefs.getBoolean("progress_enabled",false))return;
            statusDestination("Kiểu hiển thị","Thanh thẳng, vòng tròn, kích thước và vị trí",5);
            statusDestination("Nguồn tiến trình","Tải xuống, media và Google Clock",6);
            statusDestination("Màu sắc","Màu, nền và góc bo",7);
            statusDestination("Theo ứng dụng","Chọn ứng dụng và màu riêng",8);
            return;
        }
        if(statusPage==6) {
            option("Tải xuống có dữ liệu tiến độ","progress_downloads",true);
            option("Phát nhạc, video","progress_media",true);
            option("Bộ hẹn giờ Google Clock","progress_timers",true);
            return;
        }
        if(statusPage==7) {
            dropdown("Màu thanh tiến trình","progress_color_mode",
                    new String[]{"Màu theo hệ thống","Màu thông báo","Màu biểu tượng ứng dụng","Màu tùy chọn"},
                    new String[]{"dynamic","notification","app_icon","custom"},"dynamic");
            if("custom".equals(prefs.getString("progress_color_mode","dynamic")))
                field("Màu HEX","progress_custom_color","#6750A4",false);
            option("Nền đen phía sau tiến trình","progress_black_track",false);
            option("Bo tròn hai đầu","progress_rounded",true);
            return;
        }
        if(statusPage==8) {
            java.util.TreeSet<String> apps=new java.util.TreeSet<>(prefs.getStringSet(
                    "progress_known_apps",java.util.Collections.emptySet()));
            if(notificationData!=null)for(Item item:notificationData.items.values())apps.add(item.rule.pkg);
            if(apps.isEmpty())content.addView(text("Ứng dụng sẽ xuất hiện khi có thông báo tiến độ.",14,secondary,false));
            for(String pkg:apps) {
                dropdown(appName(pkg),"progress_color_"+pkg,
                        new String[]{"Theo thiết lập chung","Màu thông báo","Màu ứng dụng","Màu riêng","Tắt"},
                        new String[]{"default","notification","app_icon","custom","off"},"default");
                if(prefs.getBoolean("progress_app_"+pkg,true)) {
                    if("custom".equals(prefs.getString("progress_color_"+pkg,"default")))
                        field("Màu HEX · "+appName(pkg),"progress_custom_color_"+pkg,"#6750A4",false);
                }
            }
            return;
        }
        String[] styleLabels={"Thanh thẳng","Vòng tròn","Tắt"};
        String[] styleValues={"linear","circular","off"};
        featuredDropdown("Chiều dọc","progress_style_portrait",styleLabels,styleValues,
                prefs.getString("progress_style","linear"));
        featuredDropdown("Chiều ngang","progress_style_landscape",styleLabels,styleValues,
                prefs.getString("progress_style","linear"));
        option("Hiện trên màn hình khóa","progress_lockscreen",false);
        option("Ẩn khi toàn màn hình","progress_hide_fullscreen",false);
        section("Thanh thẳng","Điều chỉnh thanh ở mép trên hoặc dưới thanh trạng thái");
        dropdown("Vị trí thanh thẳng","progress_linear_position",
                new String[]{"Phía trên thanh trạng thái","Phía dưới thanh trạng thái"},
                new String[]{"top","bottom"},"top");
        field("Độ dày (dp)","progress_linear_thickness","3",true);
        field("Dịch chuyển (dp)","progress_linear_offset","0",true);
        section("Vòng tròn","Điều chỉnh vị trí quanh camera trước.");
        field("Đường kính (dp)","progress_circle_size","24",true);
        field("Độ dày (dp)","progress_circle_thickness","3",true);
        field("Dịch ngang (dp)","progress_circle_x","0",true);
        field("Dịch dọc (dp)","progress_circle_y","0",true);
    }

    private void renderNetworkSettings() {
        pageHeader("Tốc độ mạng",true,()->{statusPage=0;render();},false);
        option("Hiển thị tốc độ mạng","network_enabled",false);
        if(!StatusConfig.prefs(this).getBoolean("network_enabled",false))return;
        dropdown("Đơn vị","network_unit",
                new String[]{"B/s · KB/s · MB/s (1024)","B/s · KB/s · MB/s (1000)",
                        "b/s · Kb/s · Mb/s (1000)","b/s · Kib/s · Mib/s (1024)"},
                new String[]{"bytes_1024","bytes_1000","bits_1000","bits_1024"},"bytes_1024");
        option("Hiển thị /s","network_per_second",true);
        dropdown("Chu kỳ cập nhật","network_interval",
                new String[]{"0,25 giây","0,5 giây","1 giây","2 giây","3 giây","4 giây","5 giây"},
                new String[]{"250","500","1000","2000","3000","4000","5000"},"1000");
        field("Ngưỡng hiển thị (K/s; 0 = tắt)","network_threshold","0",true);
        field("Khoảng cách tới các icon (dp)","network_padding","8",true);
        field("Kích thước chữ (sp; 0 = hệ thống)","network_size","10",true);
        option("Chữ in đậm","network_bold",false);
        dropdown("Bố cục","network_layout",
                new String[]{"Hai dòng","Nằm ngang","Chiều đang hoạt động"},
                new String[]{"vertical","horizontal","active"},"vertical");
        if("vertical".equals(StatusConfig.prefs(this).getString("network_layout","vertical")))
            field("Khoảng cách hai dòng (dp)","network_line_gap","0",true);
        option("Mũi tên tải lên và tải xuống","network_arrows",true);
        if(StatusConfig.prefs(this).getBoolean("network_arrows",true)) {
            dropdown("Kiểu mũi tên","network_marker",
                    new String[]{"↑ ↓","▲ ▼","△ ▽","⇧ ⇩","⇡ ⇣","⌃ ⌄","↕ ↕","^ v","⬆ ⬇"},
                    new String[]{"arrow","triangle","outline","outline_arrow","dashed","chevron","both","ascii","block"},"arrow");
            field("Kích thước mũi tên (sp; 0 = bằng chữ)","network_marker_size","0",true);
            field("Khoảng cách mũi tên (dp)","network_marker_gap","2",true);
        }
    }

    private void renderStatusBar() {
        String title=statusPage==1?"Cử chỉ":statusPage==2?"Thanh trạng thái đôi":
                statusPage==9?"Bên trái":statusPage==10?"Bên phải":
                statusPage==11?"Thiết lập chung":statusPage==12?"Biểu tượng chỉ báo":"Thanh trạng thái";
        pageHeader(title,statusPage!=0,()->{statusPage=statusPage==12?10:statusPage>=9?2:0;render();},statusPage==0);
        if(statusPage==0) {
            statusDestination("Cử chỉ","Điều khiển độ sáng và chạm hai lần",1);
            statusDestination("Thanh trạng thái đôi","Đồng hồ, ngày, biểu tượng và kích thước",2);
            statusDestination("Thanh tiến trình","Theo dõi tải xuống, media và hẹn giờ",3);
            statusDestination("Tốc độ mạng","Theo dõi chiều tải lên và tải xuống",4);
            return;
        }
        if(statusPage==1) {
        option("Vuốt điều chỉnh độ sáng",StatusConfig.BRIGHTNESS,false);
            option("Chạm hai lần để tắt màn hình","gesture_double_tap",false);
            return;
        }
        if(statusPage==2){
            android.content.SharedPreferences preferences=StatusConfig.prefs(this);
            option("Bật thanh trạng thái đôi",StatusConfig.DUAL,
                    preferences.getBoolean(StatusConfig.LEFT,false)
                    ||preferences.getBoolean(StatusConfig.RIGHT,false));
            if(!preferences.getBoolean(StatusConfig.DUAL,
                    preferences.getBoolean(StatusConfig.LEFT,false)
                    ||preferences.getBoolean(StatusConfig.RIGHT,false)))return;
            statusDestination("Bên trái","Đồng hồ, ngày và icon thông báo",9);
            statusDestination("Bên phải","Pin và các biểu tượng chỉ báo",10);
            statusDestination("Thiết lập chung","Khoảng cách, chiều cao và phần đệm",11);
            return;
        }
        if(statusPage==9){
        option("Áp dụng bên trái", StatusConfig.LEFT, false);
        if (StatusConfig.prefs(this).getBoolean(StatusConfig.LEFT,false)) {
            section("Đồng hồ", "Nội dung ở hàng trên của thanh trạng thái.");
            dropdown("Hiển thị đồng hồ",StatusConfig.CLOCK_MODE,
                    new String[]{"Bật","Tắt","Tùy biến"},new String[]{"on","off","custom"},"on");
            String mode=StatusConfig.prefs(this).getString(StatusConfig.CLOCK_MODE,"on");
            if (!"off".equals(mode)) {
                if("custom".equals(mode))field("Định dạng đồng hồ",StatusConfig.CLOCK_CUSTOM,"HH:mm",false);
                else {
                    option("Định dạng 12 giờ",StatusConfig.CLOCK_12H,false);
                    option("Hiển thị giây",StatusConfig.CLOCK_SECONDS,false);
                }
                option("Đồng hồ in đậm",StatusConfig.CLOCK_BOLD,false);
                field("Kích thước đồng hồ (sp)",StatusConfig.CLOCK_SIZE,"12",true);
            }
            section("Ngày", "Hiển thị kế bên đồng hồ.");
            dropdown("Vị trí ngày",StatusConfig.DATE_POSITION,
                    new String[]{"Tắt","Bên trái","Bên phải"},new String[]{"off","left","right"},"off");
            if(!"off".equals(StatusConfig.prefs(this).getString(StatusConfig.DATE_POSITION,"off"))) {
                dropdown("Kiểu ngày",StatusConfig.DATE_STYLE,
                        new String[]{"EE dd/MM","dd/MM/yyyy","EEE dd/MM","Tùy biến"},
                        new String[]{"EE dd/MM","dd/MM/yyyy","EEE dd/MM","custom"},"EE dd/MM");
                if("custom".equals(StatusConfig.prefs(this).getString(StatusConfig.DATE_STYLE,"EE dd/MM")))
                    field("Định dạng ngày",StatusConfig.DATE_CUSTOM,"EE dd/MM",false);
                option("Ngày in đậm",StatusConfig.DATE_BOLD,false);
                field("Kích thước ngày (sp)",StatusConfig.DATE_SIZE,"11",true);
                field("Khoảng cách ngày với đồng hồ (dp)",StatusConfig.DATE_GAP,"6",true);
            }
            TextView formatHint=text("Ví dụ: EE dd/MM → T3 01/12. Chữ trong [ngoặc] hiển thị nguyên văn.",13,secondary,false);
            formatHint.setPadding(0,dp(8),0,dp(18));content.addView(formatHint);
            section("Biểu tượng thông báo","");
            field("Giới hạn icon (0 = tất cả)",StatusConfig.NOTIF_COUNT,"0",true);
            field("Kích thước biểu tượng (dp)",StatusConfig.ICON_SIZE,"14",true);
            field("Khoảng cách biểu tượng (dp)",StatusConfig.ICON_GAP,"2",true);
            section("Khác","");
            option("Đảo hai hàng bên trái",StatusConfig.LEFT_REVERSE,false);
        }
        return;
        }
        if(statusPage==10){
        option("Áp dụng bên phải", StatusConfig.RIGHT, false);
        if (StatusConfig.prefs(this).getBoolean(StatusConfig.RIGHT,false)) {
            statusDestination("Biểu tượng chỉ báo","Chọn các biểu tượng chuyển xuống hàng dưới",12);
            section("Kích thước biểu tượng pin","");
            field("Chiều rộng pin (dp)",StatusConfig.BATTERY_WIDTH,"24",true);
            field("Chiều cao pin (dp)",StatusConfig.BATTERY_HEIGHT,"14",true);
            section("Kích thước biểu tượng chỉ báo","");
            field("Kích thước chỉ báo (%; 100 = gốc)",StatusConfig.INDICATOR_SIZE,"100",true);
            section("Khác","");
            option("Đảo hai hàng bên phải",StatusConfig.RIGHT_REVERSE,false);
        }
        return;
        }
        if(statusPage==12){
            section("Chuyển chỉ báo xuống hàng dưới","Chỉ biểu tượng đang hoạt động mới xuất hiện trên thanh trạng thái.");
            indicatorOption("Biểu tượng pin","Pin và phần trăm pin", "right_battery",true);
            indicatorOption("Sóng di động","Sóng cuộc gọi, 3G, LTE và dữ liệu", "right_mobile",false);
            indicatorOption("Biểu tượng mạng IMS","HD Voice, VoLTE, VoWiFi và 4G+", "right_ims",false);
            indicatorOption("Báo thức","Báo thức do máy hoặc ứng dụng đặt", "right_alarm",false);
            indicatorOption("Âm lượng","Chế độ âm thanh, rung hoặc im lặng", "right_volume",false);
            indicatorOption("Chế độ máy bay","Biểu tượng chế độ máy bay", "right_airplane",false);
            indicatorOption("Wi-Fi","Kết nối Wi-Fi", "right_wifi",false);
            indicatorOption("NFC","Giao tiếp trường gần", "right_nfc",false);
            indicatorOption("Bluetooth","Kết nối Bluetooth", "right_bluetooth",false);
            indicatorOption("Tiết kiệm dữ liệu","Chế độ tiết kiệm dữ liệu di động", "right_data_saver",false);
            indicatorOption("Vị trí","Dịch vụ vị trí", "right_location",false);
            indicatorOption("Chế độ và lịch trình","Biểu tượng Chế độ và lịch trình", "right_modes",false);
            indicatorOption("Chăm sóc thiết bị","Chế độ hiệu suất", "right_device_care",false);
            indicatorOption("Điểm truy cập di động","Chia sẻ kết nối di động", "right_hotspot",false);
            indicatorOption("VPN","Mạng riêng ảo", "right_vpn",false);
            indicatorOption("Các biểu tượng khác","Các biểu tượng hệ thống chưa được liệt kê", "right_other",false);
            return;
        }
            field("Khoảng cách hai hàng (dp)",StatusConfig.ROW_GAP,"0",true);
            field("Khoảng cách với mép dưới (dp)",StatusConfig.BOTTOM_INSET,"0",true);
            field("Chiều cao thanh trạng thái (dp)",StatusConfig.HEIGHT,"35",true);
        field("Đệm bên trái (dp)",StatusConfig.LEFT_PADDING,"20",true);
        field("Đệm bên phải (dp)",StatusConfig.RIGHT_PADDING,"20",true);
    }
    private void statusDestination(String title,String detail,int destination) {
        LinearLayout card=row();card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(18),dp(20),dp(16),dp(20));
        card.setBackground(new RippleDrawable(ColorStateList.valueOf((accent&0x00ffffff)|0x32000000),
                shape(surface,26,border),shape(Color.WHITE,26,0)));
        ImageView icon=new ImageView(this);
        int resource=destination==1?R.drawable.notik_gesture:
                destination==2?R.drawable.notik_left:
                destination==9?R.drawable.notik_left:
                destination==10?R.drawable.notik_right:
                destination==12?R.drawable.notik_other:
                destination==11?R.drawable.notik_padding:
                destination==3?R.drawable.noti_ic_progress_bar_style:
                destination==4?R.drawable.notik_network:
                destination==5?R.drawable.noti_ic_linear_progress_bar:
                destination==6?R.drawable.noti_ic_download:
                destination==7?R.drawable.noti_ic_colors:
                destination==8?R.drawable.noti_ic_apps:R.drawable.notik_settings;
        icon.setImageResource(resource);
        icon.setColorFilter(accent);icon.setPadding(dp(11),dp(11),dp(11),dp(11));
        icon.setBackground(shape(iconSurface,16,0));
        LinearLayout.LayoutParams iconParams=new LinearLayout.LayoutParams(dp(48),dp(48));
        iconParams.rightMargin=dp(14);card.addView(icon,iconParams);
        LinearLayout label=column();
        label.addView(text(title,19,primary,true));
        TextView hint=text(detail,13,secondary,false);hint.setPadding(0,dp(4),0,0);label.addView(hint);
        card.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        card.addView(text("›",28,accent,true));
        boolean locked=!scopeActive && destination!=3 && destination!=5
                && destination!=6 && destination!=7 && destination!=8;
        if(locked)card.setAlpha(0.38f);
        card.setOnClickListener(v->{
            if(locked){showBottomNotice("Cấp phạm vi System UI trong LSPosed rồi khởi động lại System UI.");return;}
            statusPage=destination;render();animatePage(true);
        });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(12);content.addView(card,lp);
    }
    private void indicatorOption(String title,String detail,String key,boolean def){
        option(title,detail,key,def);
    }
    private void section(String title,String detail) {
        TextView head=text(title,19,primary,true); head.setPadding(0,dp(22),0,dp(5));content.addView(head);
        if(!detail.isEmpty()){TextView note=text(detail,13,secondary,false);
            note.setPadding(0,0,0,dp(10));content.addView(note);}
    }
    private void pageHeader(String title,boolean subpage,Runnable backAction,boolean settingsButton){
        updatePredictiveBack(subpage);
        LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0,dp(10),0,dp(7));
        if(subpage){
            ImageView back=new ImageView(this);
            back.setImageResource(R.drawable.notik_back);back.setColorFilter(accent);
            back.setPadding(dp(10),dp(10),dp(10),dp(10));
            back.setContentDescription(t("Quay lại"));back.setBackground(ripple(24));
            back.setOnClickListener(v->{backAction.run();animatePage(false);});
            line.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        }
        TextView heading=text(title,subpage?27:32,primary,true);
        heading.setLetterSpacing(-0.025f);
        heading.setPadding(dp(subpage?9:4),0,dp(4),0);
        line.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        if(settingsButton){
            ImageView icon=new ImageView(this);
            icon.setImageResource(R.drawable.notik_settings);icon.setColorFilter(accent);
            icon.setPadding(dp(11),dp(11),dp(11),dp(11));
            icon.setBackground(ripple(22));icon.setContentDescription(t("Cài đặt"));
            icon.setOnClickListener(v->{appSettings=true;render();animatePage(true);});
            line.addView(icon,new LinearLayout.LayoutParams(dp(48),dp(48)));
        }
        headerArea.addView(line);
    }
    private void featuredDropdown(String title,String key,String[] labels,String[] values,String def){
        dropdown(title,key,labels,values,def);
    }
    private void renderAppSettings(){
        pageHeader("Cài đặt",true,()->{appSettings=false;render();},false);
        appDropdown("Giao diện","theme",new String[]{"Theo hệ thống","Sáng","Tối"},
                new String[]{"system","light","dark"},"system");
        appDropdown("Ngôn ngữ","language",new String[]{"Theo hệ thống","Tiếng Việt","Tiếng Anh"},
                new String[]{"system","vi","en"},"system");
        section("Sao lưu và khôi phục","Xuất hoặc nhập tất cả thiết lập và quy tắc thông báo.");
        LinearLayout actions=row();
        MaterialButton backup=new MaterialButton(this),restore=new MaterialButton(this);
        backup.setText(t("Sao lưu"));restore.setText(t("Khôi phục"));
        backup.setIconResource(R.drawable.notik_backup);restore.setIconResource(R.drawable.notik_restore);
        backup.setOnClickListener(v->{Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE,"Notik_SB_settings.txt");
            startActivityForResult(intent,CREATE_BACKUP);});
        restore.setOnClickListener(v->{Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain");
            startActivityForResult(intent,OPEN_BACKUP);});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.rightMargin=dp(7);
        actions.addView(backup,lp);actions.addView(restore,new LinearLayout.LayoutParams(0,-2,1));
        content.addView(actions);
        section("Thông tin","");
        TextView credit=text(t("Phát triển bởi ")+"nguoiquanli",14,secondary,false);
        android.text.SpannableString linked=new android.text.SpannableString(credit.getText());
        int start=linked.length()-"nguoiquanli".length();
        linked.setSpan(new android.text.style.ClickableSpan(){
            @Override public void onClick(View view){openUrl("https://github.com/nguoiquanli/");}
            @Override public void updateDrawState(android.text.TextPaint paint){
                paint.setColor(accent);paint.setUnderlineText(true);
            }
        },start,linked.length(),33);
        credit.setText(linked);credit.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        credit.setPadding(dp(4),dp(4),dp(4),dp(4));content.addView(credit);
        MaterialButton github=new MaterialButton(this);
        github.setText("GitHub");github.setOnClickListener(v->openUrl(MODULE_GITHUB_URL));
        LinearLayout.LayoutParams githubParams=new LinearLayout.LayoutParams(-1,-2);
        githubParams.topMargin=dp(10);content.addView(github,githubParams);
    }
    private void openUrl(String url){startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url)));}
    private void appDropdown(String title,String key,String[] labels,String[] values,String def){
        TextInputLayout box=new TextInputLayout(this);
        box.setHint(t(title));box.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        box.setStartIconDrawable(key.equals("theme")?R.drawable.noti_ic_palette:R.drawable.notik_language);
        MaterialAutoCompleteTextView input=new MaterialAutoCompleteTextView(this);
        input.setInputType(InputType.TYPE_NULL);input.setKeyListener(null);
        String[] translated=new String[labels.length];for(int i=0;i<labels.length;i++)translated[i]=t(labels[i]);
        input.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,translated));
        int selected=java.util.Arrays.asList(values).indexOf(uiPrefs().getString(key,def));
        input.setText(translated[selected<0?0:selected],false);box.addView(input);
        box.setEndIconMode(TextInputLayout.END_ICON_DROPDOWN_MENU);
        input.setOnItemClickListener((parent,view,position,id)->{
            if(values[position].equals(uiPrefs().getString(key,def)))return;
            uiPrefs().edit().putString(key,values[position]).commit();
            if(key.equals("theme")){applyTheme();recreate();}
            else recreate();
        });
        LinearLayout frame=column();frame.setPadding(dp(12),dp(9),dp(12),dp(9));
        frame.setBackground(shape(surface,24,border));frame.addView(box);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);
        content.addView(frame,lp);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || data==null || data.getData()==null)return;
        try {
            if(request==CREATE_BACKUP){
                try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                    if(out==null)throw new java.io.IOException("File unavailable");
                    out.write(exportSettings().toString(2).getBytes(StandardCharsets.UTF_8));
                }
                Toast.makeText(this,t("Đã sao lưu thiết lập"),Toast.LENGTH_SHORT).show();
            }else if(request==OPEN_BACKUP){
                byte[] bytes=new byte[8*1024*1024+1];int length=0,n;
                try(InputStream in=getContentResolver().openInputStream(data.getData())){
                    if(in==null)throw new java.io.IOException("File unavailable");
                    while(length<bytes.length && (n=in.read(bytes,length,bytes.length-length))>0)length+=n;
                }
                if(length>=bytes.length)throw new java.io.IOException("Backup exceeds 8 MB");
                JSONObject backup=new JSONObject(new String(bytes,0,length,StandardCharsets.UTF_8));
                new MaterialAlertDialogBuilder(this).setTitle(t("Khôi phục thiết lập?"))
                        .setMessage(t("Thiết lập hiện tại sẽ được thay bằng nội dung tệp đã chọn."))
                        .setNegativeButton(t("Hủy"),null)
                        .setPositiveButton(t("Khôi phục"),(dialog,which)->{
                            try {importSettings(backup);Toast.makeText(this,t("Đã khôi phục thiết lập"),Toast.LENGTH_SHORT).show();
                                recreate();}
                            catch(Exception error){Toast.makeText(this,t("Tệp sao lưu không hợp lệ")+": "+error.getMessage(),Toast.LENGTH_LONG).show();}
                        }).show();
            }
        }catch(Exception error){Toast.makeText(this,t("Không đọc/ghi được tệp")+": "+error.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private JSONObject exportSettings()throws Exception{
        JSONObject root=new JSONObject();root.put("format","notik-sb-settings");root.put("version",1);
        JSONObject values=new JSONObject();
        for(Map.Entry<String,?> entry:StatusConfig.prefs(this).getAll().entrySet()){
            if(entry.getKey().equals("old_rules_migrated"))continue;
            Object value=entry.getValue();
            if(value instanceof Set){JSONArray array=new JSONArray();for(Object item:(Set<?>)value)array.put(item);value=array;}
            values.put(entry.getKey(),value);
        }
        root.put("status",values);
        JSONObject appearance=new JSONObject();appearance.put("theme",uiPrefs().getString("theme","system"));
        appearance.put("language",uiPrefs().getString("language","system"));root.put("appearance",appearance);
        for(boolean expanded:new boolean[]{false,true}){
            JSONArray rules=new JSONArray();for(Rule rule:RuleStore.load(this,expanded))rules.put(new JSONObject(rule.encode()));
            root.put(expanded?"expanded":"pinned",rules);
        }
        JSONObject snapshots=new JSONObject();
        for(Map.Entry<String,?> entry:getSharedPreferences("notik_snapshots",MODE_PRIVATE).getAll().entrySet())
            if(entry.getValue() instanceof String)snapshots.put(entry.getKey(),entry.getValue());
        root.put("snapshots",snapshots);
        return root;
    }
    private void importSettings(JSONObject root)throws Exception{
        if(!"notik-sb-settings".equals(root.getString("format")) || root.getInt("version")!=1)
            throw new IllegalArgumentException("Unsupported backup format");
        JSONObject values=root.getJSONObject("status"),appearance=root.getJSONObject("appearance");
        java.util.Map<String,Object> parsed=new HashMap<>();
        java.util.Iterator<String> keys=values.keys();
        while(keys.hasNext()){
            String key=keys.next();Object value=values.get(key);
            if(value instanceof String || value instanceof Boolean || value instanceof Integer
                    || value instanceof Long || value instanceof Float)parsed.put(key,value);
            else if(value instanceof JSONArray){Set<String> set=new java.util.HashSet<>();
                JSONArray array=(JSONArray)value;for(int i=0;i<array.length();i++)set.add(array.getString(i));
                parsed.put(key,set);
            }else throw new IllegalArgumentException("Invalid value: "+key);
        }
        Set<Rule> pinned=new java.util.HashSet<>(),expanded=new java.util.HashSet<>();
        for(int index=0;index<2;index++){
            JSONArray array=root.getJSONArray(index==0?"pinned":"expanded");
            for(int i=0;i<array.length();i++){
                JSONObject rule=array.getJSONObject(i);
                Set<Rule> target=index==0?pinned:expanded;
                target.add(new Rule(rule.getInt("u"),rule.getString("p"),rule.getInt("m"),rule.getInt("i"),
                        rule.isNull("t")?null:rule.getString("t"),rule.isNull("c")?null:rule.getString("c")));
            }
        }
        String theme=appearance.getString("theme"),language=appearance.getString("language");
        if(!java.util.Arrays.asList("system","light","dark").contains(theme)
                || !java.util.Arrays.asList("system","vi","en").contains(language))throw new IllegalArgumentException("Invalid appearance");
        JSONObject snapshots=root.optJSONObject("snapshots");
        java.util.Map<String,String> parsedSnapshots=new HashMap<>();
        if(snapshots!=null){java.util.Iterator<String> names=snapshots.keys();
            while(names.hasNext()){String name=names.next();
                Rule.parse(name);new JSONObject(snapshots.getString(name));
                parsedSnapshots.put(name,snapshots.getString(name));
            }}
        android.content.SharedPreferences.Editor editor=StatusConfig.prefs(this).edit().clear();
        for(Map.Entry<String,Object> entry:parsed.entrySet()){
            String key=entry.getKey();Object value=entry.getValue();
            if(value instanceof String)editor.putString(key,(String)value);
            else if(value instanceof Boolean)editor.putBoolean(key,(Boolean)value);
            else if(value instanceof Integer)editor.putInt(key,(Integer)value);
            else if(value instanceof Long)editor.putLong(key,(Long)value);
            else if(value instanceof Float)editor.putFloat(key,(Float)value);
            else if(value instanceof Set)editor.putStringSet(key,(Set<String>)value);
        }
        if(!editor.commit())throw new java.io.IOException("Cannot save settings");
        uiPrefs().edit().putString("theme",theme).putString("language",language).commit();
        android.content.SharedPreferences.Editor snapshotEditor=getSharedPreferences("notik_snapshots",MODE_PRIVATE).edit().clear();
        for(Map.Entry<String,String> entry:parsedSnapshots.entrySet())snapshotEditor.putString(entry.getKey(),entry.getValue());
        snapshotEditor.commit();
        RuleStore.save(this,pinned,false);RuleStore.save(this,expanded,true);
        getContentResolver().notifyChange(RuleStore.CONFIG_URI,null);
        ActiveListener.refreshProgressState();markRestart();applyTheme();
    }
    private int settingsIcon(String key){
        if(statusPage==4 || statusPage==9 || statusPage==10 || statusPage==11 || statusPage==12)return 0;
        if(key.equals(StatusConfig.BRIGHTNESS))return R.drawable.notik_brightness_swipe;
        if(key.equals(StatusConfig.DUAL))return R.drawable.notik_left;
        if(key.equals("gesture_double_tap"))return R.drawable.notik_tap_hand;
        if(key.equals(StatusConfig.LEFT))return R.drawable.notik_left;
        if(key.equals(StatusConfig.RIGHT))return R.drawable.notik_right;
        if(key.equals(StatusConfig.LEFT_REVERSE)||key.equals(StatusConfig.RIGHT_REVERSE))return R.drawable.notik_swap;
        if(key.equals(StatusConfig.LEFT_PADDING)||key.equals(StatusConfig.RIGHT_PADDING)
                ||key.equals(StatusConfig.ROW_GAP)||key.equals(StatusConfig.BOTTOM_INSET))return R.drawable.notik_padding;
        if(key.equals(StatusConfig.HEIGHT))return R.drawable.noti_ic_height;
        if(key.startsWith("clock_")||key.equals(StatusConfig.FORMAT))return R.drawable.notik_clock;
        if(key.startsWith("date_"))return R.drawable.notik_date;
        if(key.equals(StatusConfig.NOTIF_COUNT)||key.equals(StatusConfig.ICON_SIZE)
                ||key.equals(StatusConfig.ICON_GAP))return R.drawable.notik_bell;
        if(key.equals("right_wifi"))return R.drawable.notik_wifi;
        if(key.equals("right_mobile"))return R.drawable.notik_mobile;
        if(key.equals("right_airplane"))return R.drawable.notik_airplane;
        if(key.equals("right_bluetooth"))return R.drawable.notik_bluetooth;
        if(key.equals("right_alarm"))return R.drawable.notik_clock;
        if(key.equals("right_other"))return R.drawable.notik_other;
        if(key.startsWith("right_")||key.startsWith("battery_"))return R.drawable.notik_battery;
        if(key.startsWith("network_"))return R.drawable.notik_network;
        if(key.startsWith("progress_app_"))return R.drawable.noti_ic_apps;
        if(key.startsWith("progress_download"))return R.drawable.noti_ic_download;
        if(key.startsWith("progress_timer"))return R.drawable.notik_clock;
        if(key.startsWith("progress_media"))return R.drawable.noti_ic_music;
        if(key.startsWith("progress_lock"))return R.drawable.noti_ic_lockscreen;
        if(key.startsWith("progress_hide"))return R.drawable.noti_ic_fullscreen;
        if(key.startsWith("progress_black"))return R.drawable.noti_ic_contrast;
        if(key.startsWith("progress_round"))return R.drawable.noti_ic_rounded_corners;
        if(key.startsWith("progress_color")||key.startsWith("progress_custom"))return R.drawable.noti_ic_colors;
        if(key.equals("progress_circle_size"))return R.drawable.noti_ic_size;
        if(key.equals("progress_circle_thickness")||key.equals("progress_linear_thickness"))
            return R.drawable.noti_ic_height;
        if(key.equals("progress_circle_x"))return R.drawable.noti_ic_horizontal;
        if(key.equals("progress_circle_y")||key.equals("progress_linear_offset"))
            return R.drawable.noti_ic_margin_top;
        if(key.startsWith("progress_circle"))return R.drawable.noti_ic_circular_progress_bar;
        if(key.startsWith("progress_linear")||key.startsWith("progress_match"))return R.drawable.noti_ic_linear_progress_bar;
        if(key.startsWith("progress_"))return R.drawable.noti_ic_progress_bar_style;
        return R.drawable.notik_settings;
    }
    private void addSettingsIcon(LinearLayout parent,String key){
        int resource=settingsIcon(key);if(resource==0)return;
        ImageView icon=new ImageView(this);
        if(key.startsWith("progress_app_")){
            icon.setImageDrawable(appIcon(key.substring("progress_app_".length())));
            icon.setPadding(dp(4),dp(4),dp(4),dp(4));
        } else {
            icon.setImageResource(resource);icon.setColorFilter(accent);
            icon.setPadding(dp(8),dp(8),dp(8),dp(8));
        }
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(40),dp(40));
        lp.rightMargin=dp(8);parent.addView(icon,lp);
    }
    private void option(String label,String key,boolean def) {
        option(label,null,key,def);
    }
    private void option(String label,String detail,String key,boolean def) {
        LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);line.setPadding(dp(14),dp(7),dp(10),dp(7));
        boolean prominent=key.equals(StatusConfig.DUAL)||key.equals(StatusConfig.LEFT)||key.equals(StatusConfig.RIGHT)
                ||key.equals("progress_enabled")||key.equals("network_enabled");
        line.setBackground(shape(prominent?iconSurface:surface,24,prominent?accent:border));
        addSettingsIcon(line,key);
        LinearLayout labels=column();
        labels.addView(text(label,15,prominent?accent:primary,prominent));
        if(detail!=null && !detail.isEmpty()){
            TextView hint=text(detail,12,secondary,false);
            hint.setPadding(0,dp(3),0,0);labels.addView(hint);
        }
        line.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        MaterialSwitch toggle=new MaterialSwitch(this);toggle.setChecked(StatusConfig.prefs(this).getBoolean(key,def));
        line.addView(toggle); line.setOnClickListener(v -> toggle.setChecked(!toggle.isChecked()));
        toggle.setOnCheckedChangeListener((b,enabled) -> {
            android.content.SharedPreferences prefs=StatusConfig.prefs(this);
            android.content.SharedPreferences.Editor editor=prefs.edit().putBoolean(key,enabled);
            if(key.equals(StatusConfig.DUAL)&&enabled
                    &&!prefs.getBoolean(StatusConfig.LEFT,false)&&!prefs.getBoolean(StatusConfig.RIGHT,false))
                editor.putBoolean(StatusConfig.LEFT,true).putBoolean(StatusConfig.RIGHT,true);
            editor.commit();
            getContentResolver().notifyChange(RuleStore.CONFIG_URI,null);
            if(key.equals("progress_lockscreen") || key.equals("progress_enabled"))renderRestartPrompt();
            if (requiresRestart(key)) markRestart();
            if(key.startsWith("progress_"))ActiveListener.refreshProgressState();
            if (key.equals(StatusConfig.DUAL)||key.equals(StatusConfig.LEFT)||key.equals(StatusConfig.RIGHT)
                    ||key.equals("progress_enabled")||key.startsWith("progress_app_")
                    ||key.equals("progress_landscape_override")||key.equals("network_enabled")
                    ||key.equals("network_arrows"))render();
        });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);content.addView(line,lp);
    }
    private void dropdown(String title,String key,String[] labels,String[] values,String def) {
        TextInputLayout box=new TextInputLayout(this);
        boolean appColor=key.startsWith("progress_color_") && !key.equals("progress_color_mode");
        String appKey=appColor?"progress_app_"+key.substring("progress_color_".length()):null;
        if(appColor){box.setStartIconDrawable(smallAppIcon(key.substring("progress_color_".length())));
            box.setStartIconTintList(null);}
        else if(settingsIcon(key)!=0){box.setStartIconDrawable(settingsIcon(key));box.setStartIconTintList(ColorStateList.valueOf(accent));}
        box.setHint(t(title));
        box.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        MaterialAutoCompleteTextView input=new MaterialAutoCompleteTextView(this);
        input.setInputType(InputType.TYPE_NULL);
        input.setKeyListener(null);
        input.setSingleLine(true);
        String[] translated=new String[labels.length];for(int i=0;i<labels.length;i++)translated[i]=t(labels[i]);
        input.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,translated));
        String selected=StatusConfig.prefs(this).getString(key,def);
        if(appColor && !StatusConfig.prefs(this).getBoolean(appKey,true))selected="off";
        int index=java.util.Arrays.asList(values).indexOf(selected);
        input.setText(translated[index<0?0:index],false);
        box.addView(input);
        box.setEndIconMode(TextInputLayout.END_ICON_DROPDOWN_MENU);
        input.setOnItemClickListener((parent,view,position,id)->{
            String value=values[position];
            android.content.SharedPreferences prefs=StatusConfig.prefs(this);
            String previous=prefs.getString(key,def);
            if(appColor && !prefs.getBoolean(appKey,true))previous="off";
            if(value.equals(previous))return;
            android.content.SharedPreferences.Editor editor=prefs.edit();
            if(appColor){
                editor.putBoolean(appKey,!"off".equals(value));
                if(!"off".equals(value))editor.putString(key,value);
            }else editor.putString(key,value);
            editor.commit();
            getContentResolver().notifyChange(RuleStore.CONFIG_URI,null);
            if(requiresRestart(key))markRestart();
            if(key.startsWith("progress_"))ActiveListener.refreshProgressState();
            if(key.equals(StatusConfig.CLOCK_MODE)||key.equals(StatusConfig.DATE_POSITION)
                    ||key.equals(StatusConfig.DATE_STYLE)||key.equals("progress_style")
                    ||key.equals("progress_color_mode")||key.startsWith("progress_color_")
                    ||key.equals("progress_style_landscape")||key.equals("network_layout"))render();
        });
        LinearLayout frame=column();frame.setPadding(dp(12),dp(9),dp(12),dp(9));
        boolean featured=key.equals("progress_style_portrait")||key.equals("progress_style_landscape");
        frame.setBackground(shape(featured?iconSurface:surface,24,featured?accent:border));frame.addView(box);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.bottomMargin=dp(10);content.addView(frame,params);
    }
    private void field(String label,String key,String def,boolean numeric) {
        LinearLayout card=column();card.setPadding(dp(14),dp(9),dp(14),dp(9));card.setBackground(shape(surface,24,border));
        TextView fieldLabel=text(label,14,secondary,false);
        int iconResource=settingsIcon(key);
        if(iconResource!=0){Drawable drawable=getDrawable(iconResource).mutate();drawable.setTint(accent);
            fieldLabel.setCompoundDrawablePadding(dp(8));
            fieldLabel.setCompoundDrawablesRelativeWithIntrinsicBounds(drawable,null,null,null);}
        card.addView(fieldLabel);
        EditText edit=new EditText(this);edit.setSingleLine(true);edit.setTextSize(16);
        edit.setTextColor(primary);edit.setSelectAllOnFocus(true);
        edit.setBackground(shape(iconSurface,16,0));
        edit.setPadding(dp(14),dp(11),dp(14),dp(11));
        edit.setText(StatusConfig.prefs(this).getString(key,def));
        if(numeric)edit.setInputType(InputType.TYPE_CLASS_NUMBER
                |((key.equals("progress_circle_x")||key.equals("progress_circle_y")
                    ||key.equals("progress_linear_offset")
                    ||key.equals("network_padding")||key.equals("network_line_gap"))
                ?InputType.TYPE_NUMBER_FLAG_SIGNED:0));
        Runnable save=()->saveField(key,edit.getText().toString());
        edit.setOnFocusChangeListener((v,focus) -> {
            if(!focus)save.run();
            else handler.postDelayed(()->ensureFieldVisible(edit),230);
        });
        edit.setOnEditorActionListener((v,action,event) -> {
            save.run();edit.clearFocus();
            android.view.inputmethod.InputMethodManager keyboard=
                    (android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if(keyboard!=null)keyboard.hideSoftInputFromWindow(edit.getWindowToken(),0);
            return true;
        });
        if(numeric) {
            LinearLayout control=row();control.setGravity(Gravity.CENTER_VERTICAL);
            control.addView(edit,new LinearLayout.LayoutParams(0,-2,1));
            ImageView reset=new ImageView(this);
            reset.setImageResource(getResources().getIdentifier("notik_reset","drawable",getPackageName()));
            reset.setColorFilter(accent);
            reset.setPadding(dp(12),dp(12),dp(12),dp(12));
            reset.setBackground(ripple(24));
            reset.setContentDescription(t("Giữ 0,8 giây để khôi phục ")+t(label)+t(" về ")+def);
            final boolean[] completed={false};
            Runnable restore=()->{
                if(completed[0])return;completed[0]=true;
                edit.clearFocus();
                StatusConfig.prefs(this).edit().remove(key).commit();
                edit.setText(def);
                getContentResolver().notifyChange(RuleStore.CONFIG_URI,null);
                if(requiresRestart(key))markRestart();
                reset.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                Toast.makeText(this,t("Đã khôi phục mặc định"),Toast.LENGTH_SHORT).show();
            };
            final long[] pressedAt={0};
            reset.setOnTouchListener((v,event)->{
                int action=event.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN){
                    pressedAt[0]=android.os.SystemClock.uptimeMillis();completed[0]=false;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    handler.postDelayed(restore,800);
                    v.setPressed(true);return true;
                }
                if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL){
                    handler.removeCallbacks(restore);
                    if(action==MotionEvent.ACTION_UP && !completed[0]
                            && android.os.SystemClock.uptimeMillis()-pressedAt[0]>=800)restore.run();
                    v.setPressed(false);
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
                }
                return true;
            });
            reset.setOnClickListener(v->{});
            reset.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                public void onViewAttachedToWindow(View v){}
                public void onViewDetachedFromWindow(View v){handler.removeCallbacks(restore);}
            });
            control.addView(reset,new LinearLayout.LayoutParams(dp(48),dp(48)));
            card.addView(control);
        } else card.addView(edit);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);content.addView(card,lp);
    }
    private void saveField(String key,String text) {
        boolean format=key.equals(StatusConfig.FORMAT) || key.equals(StatusConfig.CLOCK_CUSTOM)
                || key.equals(StatusConfig.DATE_CUSTOM)||key.startsWith("progress_custom_color");
        if (format && text.length()>100) text=text.substring(0,100);
        if (!format) {
            try { int number=Integer.parseInt(text);
                int lower=key.startsWith("progress_circle_x")||key.startsWith("progress_circle_y")
                        ||key.equals("progress_linear_offset")
                        ||key.equals("network_padding")||key.equals("network_line_gap")?-100:
                        key.equals(StatusConfig.INDICATOR_SIZE)?50:0;
                int upper=key.equals("network_threshold")?100000:
                        key.equals(StatusConfig.BATTERY_WIDTH)?80:
                        key.equals(StatusConfig.INDICATOR_SIZE)?200:100;
                if(number<lower || number>upper) return; }
            catch(NumberFormatException e) {return;}
        }
        if(text.equals(StatusConfig.prefs(this).getString(key,"")))return;
        StatusConfig.prefs(this).edit().putString(key,text).commit();
        getContentResolver().notifyChange(RuleStore.CONFIG_URI,null);
        if(key.startsWith("progress_"))ActiveListener.refreshProgressState();
        if(requiresRestart(key))markRestart();
    }
    private void ensureFieldVisible(EditText edit){
        if(!edit.isAttachedToWindow() || !edit.hasFocus() || scroll.getHeight()==0)return;
        int[] field={0,0},viewport={0,0};
        edit.getLocationOnScreen(field);
        scroll.getLocationOnScreen(viewport);
        android.graphics.Rect visible=new android.graphics.Rect();
        edit.getWindowVisibleDisplayFrame(visible);
        int bottom=Math.min(Math.min(viewport[1]+scroll.getHeight()-scroll.getPaddingBottom(),
                visible.bottom),keyboardTop);
        int excess=field[1]+edit.getHeight()+dp(16)
                -bottom;
        if(excess>0)scroll.smoothScrollBy(0,excess);
    }
    private boolean requiresRestart(String key) {
        return key.equals(StatusConfig.DUAL)||key.equals(StatusConfig.LEFT)||key.equals(StatusConfig.RIGHT)
                ||key.equals(StatusConfig.LEFT_REVERSE)||key.equals(StatusConfig.RIGHT_REVERSE)
                ||key.equals(StatusConfig.ROW_GAP)||key.equals(StatusConfig.BOTTOM_INSET)
                ||key.equals("right_battery")||key.equals(StatusConfig.HEIGHT);
    }
    private void markRestart() {
        android.content.SharedPreferences prefs=restartPrefs();
        String baseline=prefs.getString("restart_baseline",null);
        boolean changed=baseline==null || !baseline.equals(StatusConfig.restartSignature(this));
        boolean pending=changed || prefs.getBoolean("restart_install_pending",false);
        prefs.edit().putLong("restart_requested_generation",prefs.getLong("systemui_generation",0))
                .putBoolean("restart_pending",pending).apply();renderRestartPrompt();
    }

    private void addGroup(String pkg, List<Item> group, Set<Rule> pinned, Set<Rule> expanded) {
        LinearLayout header = row();
        header.setPadding(dp(6), dp(11), dp(6), dp(11));
        header.setBackground(ripple(14));
        ImageView appIcon = new ImageView(this);
        appIcon.setImageDrawable(appIcon(pkg,group));
        header.addView(appIcon, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView label = text(displayName(pkg, group), 17, primary, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = dp(10);
        header.addView(label, lp);
        TextView count = text(String.valueOf(group.size()), 13, secondary, true);
        count.setGravity(Gravity.CENTER);
        count.setBackground(shape(iconSurface, 10, 0));
        header.addView(count, new LinearLayout.LayoutParams(dp(28), dp(24)));
        boolean open = groupOpen.getOrDefault("group:" + pkg, true);
        ImageView arrow = new ImageView(this);
        arrow.setImageResource(getResources().getIdentifier(
                "notik_arrow_left", "drawable", getPackageName()));
        arrow.setColorFilter(accent);
        arrow.setPadding(dp(8), dp(8), dp(8), dp(8));
        arrow.setPivotX(dp(19));
        arrow.setPivotY(dp(19));
        arrow.setRotation(open ? -90 : 0);
        arrow.setContentDescription(t(open ? "Thu gọn" : "Mở rộng"));
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        arrowLp.leftMargin = dp(4);
        header.addView(arrow, arrowLp);
        content.addView(header);
        LinearLayout body = column();
        body.setVisibility(open ? View.VISIBLE : View.GONE);
        content.addView(body);
        for (Item item : group) addNotification(body, item, pinned.contains(item.rule), expanded.contains(item.rule));
        header.setContentDescription(displayName(pkg, group) + ", " + group.size()
                + t(" thông báo, ") + t(open ? "đang mở rộng" : "đã thu gọn"));
        header.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            boolean next = body.getVisibility() != View.VISIBLE;
            groupOpen.put("group:" + pkg, next);
            AutoTransition transition = new AutoTransition();
            transition.setDuration(220);
            TransitionManager.beginDelayedTransition(content, transition);
            body.setVisibility(next ? View.VISIBLE : View.GONE);
            arrow.animate().rotation(next ? -90 : 0).setDuration(320)
                    .setInterpolator(EXPRESSIVE_SPRING).start();
            arrow.setContentDescription(t(next ? "Thu gọn" : "Mở rộng"));
            header.setContentDescription(displayName(pkg, group) + ", " + group.size()
                    + t(" thông báo, ") + t(next ? "đang mở rộng" : "đã thu gọn"));
        });
    }

    private void addNotification(LinearLayout body, Item item, boolean pinChecked, boolean expandChecked) {
        LinearLayout card = row();
        card.setGravity(Gravity.TOP);
        card.setPadding(dp(14), dp(14), dp(12), dp(14));
        card.setBackground(new RippleDrawable(ColorStateList.valueOf((accent & 0x00ffffff)|0x28000000),
                shape(surface, 26, border), shape(Color.WHITE, 26, 0)));
        LinearLayout.LayoutParams outer = new LinearLayout.LayoutParams(-1, -2);
        outer.bottomMargin = dp(9);
        body.addView(card, outer);

        ImageView icon = new ImageView(this);
        icon.setPadding(dp(9), dp(9), dp(9), dp(9));
        icon.setBackground(shape(iconSurface, 13, 0));
        Drawable notificationIcon = item.active == null ? null : drawable(item.active);
        if (notificationIcon != null) {
            icon.setImageDrawable(notificationIcon);
        }
        else if (item.snapshot.icon != null) {
            try {
                byte[] bytes = Base64.decode(item.snapshot.icon, Base64.DEFAULT);
                Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                icon.setImageBitmap(bitmap);
            } catch (Exception ignored) { icon.setImageDrawable(appIcon(item.rule.pkg)); }
        } else icon.setImageDrawable(appIcon(item.rule.pkg));
        card.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout info = column();
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, -2, 1);
        infoLp.leftMargin = dp(12);
        card.addView(info, infoLp);
        String title = item.snapshot.title.isEmpty() ? "Thông báo không có tiêu đề" : item.snapshot.title;
        TextView titleView = text(title, 15, primary, true);
        boolean unfolded=expandedItems.contains(item.rule);
        titleView.setMaxLines(unfolded?Integer.MAX_VALUE:2);
        titleView.setEllipsize(unfolded?null:android.text.TextUtils.TruncateAt.END);
        info.addView(titleView);
        TextView bodyText=null;
        if (!item.snapshot.body.isEmpty()) {
            bodyText = text(item.snapshot.body, 13, secondary, false);
            bodyText.setPadding(0, dp(4), 0, 0);
            bodyText.setMaxLines(unfolded?Integer.MAX_VALUE:2);
            bodyText.setEllipsize(unfolded?null:android.text.TextUtils.TruncateAt.END);
            info.addView(bodyText);
        }
        final TextView fullBody=bodyText;
        card.setOnClickListener(v->{
            boolean expand=!expandedItems.contains(item.rule);
            if(expand)expandedItems.add(item.rule);else expandedItems.remove(item.rule);
            titleView.setMaxLines(expand?Integer.MAX_VALUE:2);
            titleView.setEllipsize(expand?null:android.text.TextUtils.TruncateAt.END);
            if(fullBody!=null){
                fullBody.setMaxLines(expand?Integer.MAX_VALUE:2);
                fullBody.setEllipsize(expand?null:android.text.TextUtils.TruncateAt.END);
            }
        });
        String time = item.snapshot.postedAt > 0
                ? DateFormat.getTimeFormat(this).format(new Date(item.snapshot.postedAt)) : "";
        String meta = item.active == null ? "Không còn hoạt động · " + time : time;
        TextView detail = text(meta, 12, item.active == null ? accent : secondary, false);
        detail.setPadding(0, dp(8), 0, 0);
        info.addView(detail);

        LinearLayout selections=row(); selections.setGravity(Gravity.CENTER_VERTICAL);
        CheckBox expand=new MaterialCheckBox(this);
        expand.setContentDescription(t("Mở rộng ") + title);expand.setChecked(expandChecked);
        addCenteredCheck(selections,expand,100);
        CheckBox pin=new MaterialCheckBox(this);
        pin.setContentDescription(t("Ghim ") + title);pin.setChecked(pinChecked);
        addCenteredCheck(selections,pin,80);
        card.addView(selections);
        expand.setOnCheckedChangeListener((button,enabled) -> {
            if(enabled && item.active==null) {expand.setOnCheckedChangeListener(null);expand.setChecked(false);render();return;}
            if(!enabled && (item.active==null || !stillActive(item.rule))) {
                expand.setOnCheckedChangeListener(null);expand.setChecked(true);
                new MaterialAlertDialogBuilder(this).setTitle(t("Bỏ luôn mở rộng?"))
                        .setMessage(t("Thông báo không còn hoạt động; mục này sẽ biến mất nếu không được ghim."))
                        .setNegativeButton(t("Giữ"),null)
                        .setPositiveButton(t("Tắt"),(d,w)->setExpandRule(item,false)).show();
            } else setExpandRule(item,enabled);
        });
        pin.setOnCheckedChangeListener((button,enabled) -> {
            if(enabled) {
                if(item.active==null){pin.setOnCheckedChangeListener(null);pin.setChecked(false);return;}
                PinnedSnapshot.save(this,item.rule,item.snapshot);
                Set<Rule> selected=RuleStore.load(this);selected.add(item.rule);RuleStore.save(this,selected);refreshNotifications();
            } else if(item.active==null || !stillActive(item.rule)) {
                pin.setOnCheckedChangeListener(null);pin.setChecked(true);
                new MaterialAlertDialogBuilder(this).setTitle(t("Bỏ ghim thông báo?"))
                        .setMessage(t("Thông báo gốc không còn hoạt động. Sau khi bỏ ghim mục này có thể biến mất."))
                        .setNegativeButton(t("Giữ ghim"),null)
                        .setPositiveButton(t("Bỏ ghim"),(d,w)->unpin(item.rule)).show();
            } else unpin(item.rule);
        });
    }

    private void addCenteredCheck(LinearLayout selections,CheckBox check,int widthDp) {
        LinearLayout cell=row();cell.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cellLp=new LinearLayout.LayoutParams(dp(widthDp),dp(48));
        selections.addView(cell,cellLp);
        check.setGravity(Gravity.CENTER);
        check.setMinWidth(0);check.setMinimumWidth(0);
        cell.addView(check,new LinearLayout.LayoutParams(dp(48),dp(48)));
    }
    private void addColumnHeading(LinearLayout row,String title,int count,int widthDp){
        LinearLayout cell=row();cell.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge=text(String.valueOf(count),12,accent,true);
        badge.setGravity(Gravity.CENTER);badge.setBackground(shape(iconSurface,10,0));
        cell.addView(badge,new LinearLayout.LayoutParams(dp(24),dp(24)));
        TextView label=text(title,13,primary,true);
        LinearLayout.LayoutParams labelLp=new LinearLayout.LayoutParams(-2,-2);
        labelLp.leftMargin=dp(4);cell.addView(label,labelLp);
        row.addView(cell,new LinearLayout.LayoutParams(dp(widthDp),dp(34)));
    }

    private void setExpandRule(Item item, boolean enabled) {
                if (enabled) PinnedSnapshot.save(this, item.rule, item.snapshot);
                Set<Rule> selected = RuleStore.load(this, true);
                if (enabled) selected.add(item.rule); else selected.remove(item.rule);
                RuleStore.save(this, selected, true);
                if (!enabled && !RuleStore.load(this).contains(item.rule))
                    PinnedSnapshot.remove(this, item.rule);
                refreshNotifications();
    }

    private android.content.SharedPreferences restartPrefs() {
        return createDeviceProtectedStorageContext()
                .getSharedPreferences("notik_runtime", MODE_PRIVATE);
    }

    private void requestRestartAfterInstallOrUpdate(android.content.SharedPreferences prefs) {
        try {
            long installedAt = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
            if (installedAt > 0 && prefs.getLong("last_seen_package_update_time", -1) != installedAt) {
                prefs.edit().putLong("last_seen_package_update_time", installedAt)
                        .putLong("restart_requested_generation",
                                prefs.getLong("systemui_generation", 0))
                        .putLong("restart_update_grace_until",System.currentTimeMillis()+10000)
                        .putBoolean("restart_install_pending",true)
                        .putBoolean("restart_pending", true).apply();
            }
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
    }

    private void reconcileRestartPrompt() {
        android.content.SharedPreferences prefs = restartPrefs();
        if (prefs.getBoolean("restart_pending", false)
                && prefs.getLong("systemui_generation", 0)
                > prefs.getLong("restart_requested_generation", 0)) {
            long generation=prefs.getLong("systemui_generation",0);
            long grace=prefs.getLong("restart_update_grace_until",0);
            if(grace>0 && prefs.getLong("systemui_started_at",0)<=grace){
                // A module update can reload SystemUI while the first screen is opening.
                // Ignore that early start; keep the prompt until a subsequent restart.
                prefs.edit().putLong("restart_requested_generation",generation)
                        .remove("restart_update_grace_until").apply();
                return;
            }
            prefs.edit().putBoolean("restart_pending", false)
                    .putBoolean("restart_install_pending",false)
                    .remove("restart_update_grace_until").apply();
            renderRestartPrompt();
        }
    }

    private void renderRestartPrompt() {
        if (restartArea == null) return;
        restartArea.removeAllViews();
        if(appSettings){restartArea.setVisibility(View.GONE);return;}
        boolean pending = restartPrefs().getBoolean("restart_pending", false);
        boolean accessNeeded=StatusConfig.prefs(this).getBoolean("progress_enabled",false)
                && StatusConfig.prefs(this).getBoolean("progress_lockscreen",false)
                && !scopeActive
                && !ProgressAccessService.isEnabled(this);
        boolean overlayNeeded=StatusConfig.prefs(this).getBoolean("progress_enabled",false)
                && !scopeActive && !Settings.canDrawOverlays(this);
        boolean notice=bottomNotice!=null && android.os.SystemClock.uptimeMillis()<noticeUntil;
        restartArea.setVisibility(pending||accessNeeded||overlayNeeded||notice?View.VISIBLE:View.GONE);
        if(notice)addBottomBanner(bottomNotice,
                bottomNotice.contains("LSPosed")?"Khởi động lại":null,
                ()->restartSystemUi());
        if(overlayNeeded)addBottomBanner("Cho phép hiển thị trên ứng dụng khác để dùng thanh tiến trình không cần LSPosed",
                "Mở cài đặt",()->openOverlaySettings());
        if(accessNeeded)addBottomBanner("Bật Trợ năng để hiện tiến trình trên màn hình khóa",
                "Mở cài đặt",()->openAccessibilitySettings());
        if (!pending) return;
        LinearLayout banner = row();
        banner.setPadding(dp(14), dp(12), dp(12), dp(12));
        banner.setBackground(shape(surface,20,border));
        TextView message = text("Khởi động lại System UI để áp dụng thay đổi", 13,
                primary, true);
        banner.addView(message, new LinearLayout.LayoutParams(0, -2, 1));
        MaterialButton restart = new MaterialButton(this);
        restart.setText(t("Khởi động lại"));
        restart.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            restartSystemUi();
        });
        banner.addView(restart);
        addFloatingBanner(banner);
    }
    private void addBottomBanner(String message,String action,Runnable click){
        LinearLayout banner=row();banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setPadding(dp(14),dp(10),dp(12),dp(10));
        banner.setBackground(shape(surface,20,border));
        banner.addView(text(message,13,primary,true),new LinearLayout.LayoutParams(0,-2,1));
        if(action!=null){MaterialButton button=new MaterialButton(this);
            button.setText(t(action));button.setOnClickListener(v->click.run());banner.addView(button);}
        addFloatingBanner(banner);
    }
    private void addFloatingBanner(LinearLayout banner){
        android.widget.FrameLayout holder=new android.widget.FrameLayout(this);
        final int space=dp(22),radius=dp(20);
        holder.setPadding(space,space,space,space);
        holder.setClipChildren(false);
        holder.setLayerType(View.LAYER_TYPE_SOFTWARE,null);
        holder.setBackground(new android.graphics.drawable.Drawable(){
            private final android.graphics.Paint paint=new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(android.graphics.Canvas canvas){
                android.graphics.Rect b=getBounds();
                paint.setColor(surface);
                paint.setShadowLayer(dp(17),0,0,0xC0000000);
                canvas.drawRoundRect(new android.graphics.RectF(b.left+space,b.top+space,
                        b.right-space,b.bottom-space),radius,radius,paint);
                paint.clearShadowLayer();
            }
            @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
            @Override public void setColorFilter(android.graphics.ColorFilter colorFilter){
                paint.setColorFilter(colorFilter);invalidateSelf();}
            @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
        });
        holder.addView(banner,new android.widget.FrameLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);
        layout.setMargins(dp(2),0,dp(2),0);
        restartArea.addView(holder,layout);
    }
    private void openAccessibilitySettings(){
        android.content.ComponentName service=new android.content.ComponentName(this,ProgressAccessService.class);
        Intent details=new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS");
        details.putExtra("android.provider.extra.ACCESSIBILITY_SERVICE_COMPONENT_NAME",service.flattenToString());
        try{startActivity(details);}catch(Exception error){startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));}
    }
    private void openOverlaySettings(){
        Intent intent=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:"+getPackageName()));
        try{startActivity(intent);}catch(Exception error){startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));}
    }

    private void restartSystemUi() {
        restartPrefs().edit().remove("restart_update_grace_until").apply();
        Toast.makeText(this, t("Đang yêu cầu quyền root…"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                if (!"0".equals(runRoot("id -u"))) {
                    restartMessage("Cần cấp quyền root để khởi động lại System UI");
                    return;
                }
                String ids = runRoot("pidof com.android.systemui");
                if (ids == null || ids.isEmpty()) {
                    restartMessage("Không tìm thấy tiến trình System UI");
                    return;
                }
                int count = 0;
                for (String id : ids.split("\\s+")) {
                    if (!id.matches("[0-9]+")) continue;
                    if (runRoot("kill -TERM " + id) != null) count++;
                }
                if (count == 0) {
                    restartMessage("Không khởi động lại được System UI");
                    return;
                }
                runOnUiThread(() -> {
                    Toast.makeText(this, t("Đang chờ System UI khởi động lại"), Toast.LENGTH_SHORT).show();
                });
            } catch (Exception error) {
                restartMessage("Cần cấp quyền root để khởi động lại System UI");
            }
        }, "notik-restart-systemui").start();
    }

    private String runRoot(String command) throws Exception {
        Process process = new ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true).start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            return null;
        }
        String output = new String(process.getInputStream().readAllBytes(),
                StandardCharsets.UTF_8).trim();
        return process.exitValue() == 0 ? output : null;
    }

    private void restartMessage(String message) {
        runOnUiThread(() -> Toast.makeText(this, t(message), Toast.LENGTH_LONG).show());
    }

    private boolean stillActive(Rule rule) {
        ActiveListener listener = ActiveListener.instance;
        if (listener == null) return false;
        try {
            StatusBarNotification[] active = listener.getActiveNotifications();
            if (active != null) for (StatusBarNotification sbn : active)
                if (sbn != null && sbn.getNotification() != null && rule.matches(sbn)) return true;
        } catch (Exception ignored) { }
        return false;
    }

    private void unpin(Rule rule) {
        Set<Rule> selected = RuleStore.load(this);
        selected.remove(rule);
        RuleStore.save(this, selected);
        if (!RuleStore.load(this, true).contains(rule)) PinnedSnapshot.remove(this, rule);
        refreshNotifications();
    }

    private Drawable drawable(StatusBarNotification sbn) {
        try {
            Context appContext = createPackageContext(sbn.getPackageName(), 0);
            return sbn.getNotification().getSmallIcon().loadDrawable(appContext);
        } catch (Exception ignored) {
            try { return sbn.getNotification().getSmallIcon().loadDrawable(this); }
            catch (Exception ignoredAgain) { return null; }
        }
    }

    private Drawable appIcon(String pkg) {
        try { return getPackageManager().getApplicationIcon(pkg); }
        catch (PackageManager.NameNotFoundException ignored) {
            return getPackageManager().getDefaultActivityIcon();
        }
    }
    private Drawable smallAppIcon(String pkg) {
        int size=dp(24);
        Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Drawable icon=appIcon(pkg);
        android.graphics.Rect bounds=icon.copyBounds();
        try {
            icon.setBounds(0,0,size,size);
            icon.draw(new Canvas(bitmap));
        } finally {icon.setBounds(bounds);}
        return new BitmapDrawable(getResources(),bitmap);
    }
    private Drawable appIcon(String pkg,List<Item> items) {
        try { return getPackageManager().getApplicationIcon(pkg); }
        catch (PackageManager.NameNotFoundException ignored) {
            for(Item item:items)if(item.active!=null) {
                Drawable candidate=drawable(item.active);
                if(candidate!=null)return candidate;
            }
            return getPackageManager().getDefaultActivityIcon();
        }
    }

    private String appName(String pkg) {
        try {
            ApplicationInfo app = getPackageManager().getApplicationInfo(pkg, 0);
            return getPackageManager().getApplicationLabel(app).toString();
        } catch (PackageManager.NameNotFoundException ignored) { return pkg; }
    }

    private String displayName(String pkg, List<Item> items) {
        String name = appName(pkg);
        if (!name.equals(pkg)) return name;
        for (Item item : items) {
            if (item.snapshot.label != null && !item.snapshot.label.isEmpty()
                    && !item.snapshot.label.equals(pkg)) return item.snapshot.label;
        }
        return pkg;
    }

    private int dp(int dp) { return (int) (dp * getResources().getDisplayMetrics().density + .5f); }
    private String displayLanguage(){
        String selected=uiPrefs().getString("language","system");
        if("vi".equals(selected)||"en".equals(selected))return selected;
        Locale system=android.content.res.Resources.getSystem()
                .getConfiguration().getLocales().get(0);
        return "vi".equals(system.getLanguage())?"vi":"en";
    }
    private String t(String value){return "en".equals(displayLanguage())
            ?UiStrings.english(value):value;}
    private LinearLayout row() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.HORIZONTAL);
        result.setGravity(Gravity.CENTER_VERTICAL);
        return result;
    }
    private LinearLayout column() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }
    private TextView text(String value, int sp, int color, boolean bold) {
        TextView result = new TextView(this);
        result.setText(t(value));
        result.setTextSize(sp);
        result.setTextColor(color);
        if (bold) result.setTypeface(null, 1);
        return result;
    }
    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(color);
        result.setCornerRadius(dp(radius));
        if (stroke != 0) result.setStroke(dp(1), stroke);
        return result;
    }
    private int themeColor(int attribute,int fallback) {
        return MaterialColors.getColor(this,attribute,fallback);
    }
    private int dynamic(String name,int fallback) {
        int id=getResources().getIdentifier(name,"color","android");
        return id==0?fallback:getColor(id);
    }
    private RippleDrawable ripple(int radius) {
        return new RippleDrawable(ColorStateList.valueOf((accent & 0x00ffffff) | 0x32000000),
                shape(Color.TRANSPARENT, radius, 0), shape(Color.WHITE, radius, 0));
    }

    private static final class Item {
        final Rule rule;
        final StatusBarNotification active;
        final PinnedSnapshot snapshot;
        Item(Rule rule, StatusBarNotification active, PinnedSnapshot snapshot) {
            this.rule = rule;
            this.active = active;
            this.snapshot = snapshot;
        }
    }
}

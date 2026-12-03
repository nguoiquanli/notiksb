package com.nguoiquanli.notiksb;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.service.notification.StatusBarNotification;
import androidx.palette.graphics.Palette;

/** Reads only notifications already delivered to Notik's notification listener. */
final class ProgressTracker {
    private static final String PREFS="notik_progress_runtime";
    private static final java.util.Map<String,Integer> ICON_COLORS=new java.util.HashMap<>();
    private static final java.util.Map<String,Integer> ART_COLORS=
            new java.util.LinkedHashMap<String,Integer>(32,0.75f,true){
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,Integer> eldest){
                    return size()>32;
                }
            };
    private static final java.util.Map<String,Movement> MOVEMENTS=new java.util.HashMap<>();
    private static final long STALL_MS=5000;
    private ProgressTracker() { }

    static boolean refresh(ActiveListener listener) {
        if(listener==null)return false;
        SharedPreferences settings=StatusConfig.prefs(listener);
        Candidate best=null;
        if(settings.getBoolean("progress_enabled",false))try {
            StatusBarNotification[] active=listener.getActiveNotifications();
            java.util.Set<String> seen=new java.util.HashSet<>();
            if(active!=null)for(StatusBarNotification sbn:active) {
                if(sbn==null || sbn.getNotification()==null
                        || !Process.myUserHandle().equals(sbn.getUser())
                        || !settings.getBoolean("progress_app_"+sbn.getPackageName(),true))continue;
                Candidate candidate=fromNotification(listener,sbn,settings);
                if(candidate!=null){
                    String key=sbn.getKey();seen.add(key);
                    Movement movement=MOVEMENTS.get(key);
                    long now=SystemClock.elapsedRealtime();
                    if(movement==null){movement=new Movement();movement.changedAt=now;MOVEMENTS.put(key,movement);}
                    else if(movement.position!=candidate.position || movement.max!=candidate.max
                            || !movement.kind.equals(candidate.kind))movement.changedAt=now;
                    movement.position=candidate.position;movement.max=candidate.max;
                    movement.kind=candidate.kind;
                    candidate.moving=now-movement.changedAt<STALL_MS;
                }
                if(candidate!=null)remember(settings,candidate.pkg);
                if(candidate!=null && (best==null || candidate.moving && !best.moving
                        || candidate.moving==best.moving && (candidate.priority>best.priority
                        || candidate.priority==best.priority && candidate.postedAt>best.postedAt)))
                    best=candidate;
            }
            if(active!=null)MOVEMENTS.keySet().retainAll(seen);
        } catch(Throwable ignored) { }
        save(listener,best);
        return best!=null;
    }
    static void clear(Context context) { save(context,null); }
    private static Candidate fromNotification(Context context,StatusBarNotification sbn,
            SharedPreferences settings) {
        Notification n=sbn.getNotification();Bundle extras=n.extras;
        if(extras==null)return null;
        long now=SystemClock.elapsedRealtime();
        Candidate c=new Candidate();c.pkg=sbn.getPackageName();c.postedAt=sbn.getPostTime();
        // Notification templates ignore the supplied alpha; our Paint must not.
        c.color=n.color==Notification.COLOR_DEFAULT?0:(n.color|0xff000000);
        String mode=settings.getString("progress_color_"+c.pkg,"default");
        if("default".equals(mode))mode=settings.getString("progress_color_mode","dynamic");
        if("app_icon".equals(mode)||"notification".equals(mode) && c.color==0){
            if("notification".equals(mode) && n.getLargeIcon()!=null)try {
                c.iconColor=sampleColor(n.getLargeIcon().loadDrawable(context));
            }catch(Throwable ignored){ }
            if(c.iconColor==0)c.iconColor=iconColor(context,c.pkg);
        }
        if(settings.getBoolean("progress_downloads",true)) {
            int max=extras.getInt(Notification.EXTRA_PROGRESS_MAX,0);
            int value=extras.getInt(Notification.EXTRA_PROGRESS,0);
            if(max>0 && value>=0 && !extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE,false)) {
                c.kind="download";c.priority=2;c.max=max;c.position=Math.min(value,max);
                c.expires=Long.MAX_VALUE;return c;
            }
        }
        if(settings.getBoolean("progress_timers",true)
                && "com.google.android.deskclock".equals(sbn.getPackageName())) {
            String sort=n.getSortKey();
            if(sort!=null && sort.contains("RUNNING")) {
                long left=-1,total=-1;
                for(String part:sort.split("\\|")) {
                    if(part.contains("⏳"))left=parseTime(part.substring(part.indexOf("⏳")+"⏳".length()));
                    if(part.contains("Σ"))total=parseTime(part.substring(part.indexOf('Σ')+1));
                }
                if(total>0 && left>=0 && left<=total) {
                    c.kind="timer";c.priority=1;c.max=total;c.position=left;
                    c.speed=-1;c.updated=now;c.expires=now+left+1000;return c;
                }
            }
        }
        if(settings.getBoolean("progress_media",true))try {
            MediaSession.Token token=extras.getParcelable(Notification.EXTRA_MEDIA_SESSION,MediaSession.Token.class);
            if(token!=null) {
                MediaController controller=new MediaController(context,token);
                PlaybackState state=controller.getPlaybackState();
                MediaMetadata metadata=controller.getMetadata();
                long duration=metadata==null?0:metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
                if(state!=null && state.getState()==PlaybackState.STATE_PLAYING && duration>0) {
                    c.kind="media";c.priority=0;c.max=duration;
                    if("notification".equals(mode) && metadata!=null){
                        int artworkColor=albumColor(metadata,c.pkg,duration);
                        if(artworkColor!=0)c.color=artworkColor;
                    }
                    c.speed=state.getPlaybackSpeed();
                    long age=Math.max(0,now-state.getLastPositionUpdateTime());
                    c.position=Math.max(0,Math.min(duration,
                            state.getPosition()+(long)(age*c.speed)));
                    c.updated=now;c.expires=now+30000;return c;
                }
            }
        } catch(Throwable ignored) { }
        return null;
    }
    private static int iconColor(Context context,String pkg) {
        synchronized(ICON_COLORS){if(ICON_COLORS.containsKey(pkg))return ICON_COLORS.get(pkg);}
        int color=0;
        try {
            color=sampleColor(context.getPackageManager().getApplicationIcon(pkg));
        } catch(Throwable ignored) { }
        synchronized(ICON_COLORS){ICON_COLORS.put(pkg,color);}
        return color;
    }
    private static int albumColor(MediaMetadata metadata,String pkg,long duration){
        try{
            Bitmap artwork=metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if(artwork==null)artwork=metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if(artwork==null)artwork=metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if(artwork==null || artwork.isRecycled())return 0;
            // The same media ID/title can first publish a placeholder, then real artwork.
            // Include image content so the placeholder's cached color cannot outlive it.
            String key=pkg+'|'+metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
                    +'|'+duration+'|'+artworkFingerprint(artwork);
            synchronized(ART_COLORS){
                Integer cached=ART_COLORS.get(key);
                if(cached!=null)return cached;
            }
            int color=sampleColor(artwork);
            if(color!=0)synchronized(ART_COLORS){ART_COLORS.put(key,color);}
            return color;
        }catch(Throwable ignored){return 0;}
    }
    private static long artworkFingerprint(Bitmap bitmap){
        long hash=0xcbf29ce484222325L;
        hash=(hash^bitmap.getWidth())*0x100000001b3L;
        hash=(hash^bitmap.getHeight())*0x100000001b3L;
        // Sample across the image, rather than relying on the bitmap object's identity.
        // MediaController can parcel a new Bitmap instance on each metadata read.
        for(int y=0;y<8;y++)for(int x=0;x<8;x++)
            hash=(hash^bitmap.getPixel((int)((long)x*(bitmap.getWidth()-1)/7),
                    (int)((long)y*(bitmap.getHeight()-1)/7)))*0x100000001b3L;
        return hash;
    }
    private static int sampleColor(Drawable icon) {
        if(icon==null)return 0;
        Bitmap bitmap=null;
        Rect previous=icon.copyBounds();
        try {
            bitmap=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(bitmap);icon.setBounds(0,0,64,64);icon.draw(canvas);
            return sampleColor(bitmap);
        } catch(Throwable ignored) { }
        finally {icon.setBounds(previous);if(bitmap!=null)bitmap.recycle();}
        return 0;
    }
    private static int sampleColor(Bitmap bitmap){
        if(bitmap==null || bitmap.isRecycled())return 0;
        try{
            Palette palette=Palette.from(bitmap).generate();
            Palette.Swatch swatch=palette.getLightMutedSwatch();
            if(swatch==null)swatch=palette.getVibrantSwatch();
            if(swatch==null)swatch=palette.getDominantSwatch();
            return swatch==null?0:swatch.getRgb();
        }catch(Throwable ignored){return 0;}
    }
    private static void remember(SharedPreferences prefs,String pkg) {
        java.util.Set<String> known=prefs.getStringSet("progress_known_apps",java.util.Collections.emptySet());
        if(known.contains(pkg))return;
        java.util.Set<String> updated=new java.util.HashSet<>(known);updated.add(pkg);
        prefs.edit().putStringSet("progress_known_apps",updated).apply();
    }
    private static long parseTime(String raw) {
        String[] parts=raw.trim().split(":");long result=0;
        for(String part:parts)try {result=result*60+Long.parseLong(part.trim());}
        catch(NumberFormatException error) {return -1;}
        return parts.length>0 && parts.length<=3?result*1000:-1;
    }
    private static void save(Context context,Candidate c) {
        SharedPreferences prefs=context.createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        String key=c==null?"":c.pkg+"|"+c.kind+"|"+c.position+"|"+c.max+"|"+c.updated+"|"+c.color+"|"+c.iconColor;
        if(key.equals(prefs.getString("signature","")))return;
        SharedPreferences.Editor editor=prefs.edit().putString("signature",key);
        if(c==null)editor.clear().putString("signature","");
        else editor.putString("package",c.pkg).putString("kind",c.kind)
                .putLong("position",c.position).putLong("max",c.max)
                .putLong("updated",c.updated).putLong("expires",c.expires)
                .putFloat("speed",c.speed).putInt("color",c.color).putInt("icon_color",c.iconColor);
        if(editor.commit())context.getContentResolver().notifyChange(RuleStore.PROGRESS_URI,null);
    }
    private static final class Candidate {
        String pkg,kind;long position,max,updated,expires,postedAt;float speed;int color,iconColor,priority;
        boolean moving;
    }
    private static final class Movement {String kind;long position,max,changedAt;}
}

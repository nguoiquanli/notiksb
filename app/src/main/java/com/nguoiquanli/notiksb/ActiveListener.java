package com.nguoiquanli.notiksb;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

public final class ActiveListener extends NotificationListenerService {
    static volatile ActiveListener instance;
    private final android.os.Handler progressHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable mediaUpdate=()->refreshProgress();
    private AppProgressOverlay overlay;
    static void refreshProgressState(){
        ActiveListener listener=instance;
        if(listener!=null)listener.runOnMain();
    }
    private void runOnMain(){progressHandler.post(this::refreshProgress);}
    private void refreshProgress() {
        progressHandler.removeCallbacks(mediaUpdate);
        boolean tracking=ProgressTracker.refresh(this);
        // Playback metadata can briefly disappear when a media session changes
        // tracks. Keep polling so the progress view can recover by itself.
        android.content.SharedPreferences prefs=StatusConfig.prefs(this);
        if(prefs.getBoolean("progress_enabled",false)
                && (tracking || prefs.getBoolean("progress_media",true)))
            progressHandler.postDelayed(mediaUpdate,tracking?2500:5000);
        if(overlay!=null)overlay.update();
    }
    @Override public void onListenerConnected() {
        if(overlay==null){overlay=new AppProgressOverlay(this);overlay.start();}
        instance = this; refreshProgress();MainActivity.requestRefresh();
    }
    @Override public void onListenerDisconnected() {
        progressHandler.removeCallbacks(mediaUpdate);ProgressTracker.clear(this);
        if(overlay!=null){overlay.stop();overlay=null;}
        instance = null;MainActivity.requestRefresh();
    }
    @Override public void onDestroy() {
        progressHandler.removeCallbacks(mediaUpdate);ProgressTracker.clear(this);
        if(overlay!=null){overlay.stop();overlay=null;}
        instance = null;super.onDestroy();
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn != null && sbn.getNotification() != null) {
            java.util.Set<Rule> selected = RuleStore.load(this);
            selected.addAll(RuleStore.load(this, true));
            for (Rule rule : selected) {
                if (rule.matches(sbn)) PinnedSnapshot.save(this, rule, PinnedSnapshot.capture(this, sbn));
            }
        }
        refreshProgress();
        MainActivity.requestRefresh();
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        refreshProgress();
        MainActivity.requestRefresh();
    }
}

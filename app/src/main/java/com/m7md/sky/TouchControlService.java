package com.m7md.sky;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

public class TouchControlService extends AccessibilityService {
    public static final String ACTION_CONTROL = "com.m7md.sky.ACCESS_ACTION";
    public static final String EXTRA_COMMAND = "command";

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
    }

    @Override public void onStartCommandCompat(Intent intent) { }

    @Override public void onCreate() {
        super.onCreate();
    }

    @Override public boolean onUnbind(Intent intent) {
        return super.onUnbind(intent);
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
    }

    public void runCommand(String command) {
        switch (command) {
            case "BACK": performGlobalAction(GLOBAL_ACTION_BACK); break;
            case "HOME": performGlobalAction(GLOBAL_ACTION_HOME); break;
            case "RECENTS": performGlobalAction(GLOBAL_ACTION_RECENTS); break;
            case "NOTIFICATIONS": performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); break;
            case "QUICK_SETTINGS": performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS); break;
        }
    }
}

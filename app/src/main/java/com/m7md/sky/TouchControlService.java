package com.m7md.sky;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.os.Build;
import android.view.accessibility.AccessibilityEvent;

public class TouchControlService extends AccessibilityService {
    public static final String ACTION_CONTROL = "com.m7md.sky.ACCESS_ACTION";
    public static final String EXTRA_COMMAND = "command";

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
    }

    private final BroadcastReceiver commands = new BroadcastReceiver() {\n        @Override public void onReceive(Context context, Intent intent) {\n            String command = intent.getStringExtra(EXTRA_COMMAND);\n            if (command != null) runCommand(command);\n        }\n    };\n\n    @Override public void onCreate() {\n        super.onCreate();\n        IntentFilter filter = new IntentFilter(ACTION_CONTROL);\n        if (Build.VERSION.SDK_INT >= 33) registerReceiver(commands, filter, Context.RECEIVER_NOT_EXPORTED);\n        else registerReceiver(commands, filter);\n    }

    @Override public void onDestroy() {\n        try { unregisterReceiver(commands); } catch (Exception ignored) { }\n        super.onDestroy();\n    }\n\n    @Override public boolean onUnbind(Intent intent) {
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

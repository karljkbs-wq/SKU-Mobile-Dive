package com.m7md.sky;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.*;
import android.graphics.Path;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

public class TouchControlService extends AccessibilityService {
    public static final String ACTION_CONTROL = "com.m7md.sky.ACCESS_ACTION";
    public static final String EXTRA_COMMAND = "command";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final BroadcastReceiver commands = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String command = intent.getStringExtra(EXTRA_COMMAND);
            if (command == null) return;
            switch (command) {
                case "BACK": performGlobalAction(GLOBAL_ACTION_BACK); break;
                case "HOME": performGlobalAction(GLOBAL_ACTION_HOME); break;
                case "RECENTS": performGlobalAction(GLOBAL_ACTION_RECENTS); break;
                case "NOTIFICATIONS": performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); break;
                case "QUICK_SETTINGS": performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS); break;
                case "NEXT_VIDEO": swipeUp(); break;
                case "MEDIA_PLAY_PAUSE": toggleMediaPlayback(); break;
                case "OPEN_COMMENTS": handler.postDelayed(() -> clickCommentControl(), 500); break;
                case "PUBLISH_COMMENT": handler.postDelayed(() -> clickPublishButton(), 500); break;
                default:
                    if (command.startsWith("TYPE:")) {
                        String value = command.substring(5);
                        handler.postDelayed(() -> typeIntoFocusedField(value), 600);
                    }
                    break;
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        IntentFilter filter = new IntentFilter(ACTION_CONTROL);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(commands, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(commands, filter);
    }

    private void toggleMediaPlayback() {
        android.media.AudioManager audio = (android.media.AudioManager)getSystemService(AUDIO_SERVICE);
        if (audio == null) return;
        long now = android.os.SystemClock.uptimeMillis();
        android.view.KeyEvent down = new android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0);
        android.view.KeyEvent up = new android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0);
        audio.dispatchMediaKeyEvent(down);
        audio.dispatchMediaKeyEvent(up);
    }

    private void swipeUp() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float x = dm.widthPixels * 0.5f;
        Path path = new Path();
        path.moveTo(x, dm.heightPixels * 0.78f);
        path.lineTo(x, dm.heightPixels * 0.25f);
        GestureDescription.StrokeDescription stroke =
            new GestureDescription.StrokeDescription(path, 80, 350);
        dispatchGesture(new GestureDescription.Builder().addStroke(stroke).build(), null, null);
    }

    private void clickCommentControl() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        try {
            if (clickMatching(root, "comments")) return;
            if (clickMatching(root, "comment")) return;
            if (clickMatching(root, "تعليق")) return;
            clickMatching(root, "التعليقات");
        } finally { root.recycle(); }
    }

    private boolean clickMatching(AccessibilityNodeInfo node, String term) {
        if (node == null) return false;
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        boolean match = (text != null && text.toString().toLowerCase().contains(term.toLowerCase()))
            || (desc != null && desc.toString().toLowerCase().contains(term.toLowerCase()));
        if (match) {
            AccessibilityNodeInfo target = node;
            while (target != null) {
                if (target.isClickable()) return target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                AccessibilityNodeInfo parent = target.getParent();
                if (target != node) target.recycle();
                target = parent;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                boolean done = clickMatching(child, term);
                child.recycle();
                if (done) return true;
            }
        }
        return false;
    }


    private void clickPublishButton() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        try {
            if (clickExactButton(root, "نشر")) return;
            clickExactButton(root, "Post");
        } finally { root.recycle(); }
    }

    private boolean clickExactButton(AccessibilityNodeInfo node, String label) {
        if (node == null) return false;
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        boolean match = (text != null && text.toString().trim().equalsIgnoreCase(label))
            || (desc != null && desc.toString().trim().equalsIgnoreCase(label));
        if (match && node.isEnabled()) {
            AccessibilityNodeInfo target = AccessibilityNodeInfo.obtain(node);
            try {
                while (target != null) {
                    if (target.isClickable()) return target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    AccessibilityNodeInfo parent = target.getParent();
                    target.recycle();
                    target = parent;
                }
            } finally { if (target != null) target.recycle(); }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                boolean done = clickExactButton(child, label);
                child.recycle();
                if (done) return true;
            }
        }
        return false;
    }

    private void typeIntoFocusedField(String value) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        try {
            AccessibilityNodeInfo field = findEditable(root);
            if (field != null) {
                android.os.Bundle args = new android.os.Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
                field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
                field.recycle();
            }
        } finally { root.recycle(); }
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isEditable() && node.isEnabled()) return AccessibilityNodeInfo.obtain(node);
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                AccessibilityNodeInfo found = findEditable(child);
                child.recycle();
                if (found != null) return found;
            }
        }
        return null;
    }

    @Override protected void onServiceConnected() { super.onServiceConnected(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        try { unregisterReceiver(commands); } catch (Exception ignored) { }
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
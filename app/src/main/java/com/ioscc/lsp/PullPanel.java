package com.ioscc.lsp;

import android.view.MotionEvent;

/** A pull-down overlay (Control Center / Notification Center) opened from the status bar. */
interface PullPanel {
    boolean canClaim(float rawX);
    void onExternalTouch(MotionEvent e);
    boolean isShowing();
    void closeNow();
}

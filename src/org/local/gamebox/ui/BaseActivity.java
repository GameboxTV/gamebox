package org.local.gamebox.ui;

import android.app.Activity;
import android.os.Bundle;

/** Base activity: wires up Notify overlay + Ui density. */
public abstract class BaseActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        Notify.attach(this);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent ev) {
        if (ActionMenu.handleKeyEvent(ev)) return true;
        return super.dispatchKeyEvent(ev);
    }

    @Override
    public boolean onGenericMotionEvent(android.view.MotionEvent ev) {
        if (ActionMenu.handleMotionEvent(ev)) return true;
        return super.onGenericMotionEvent(ev);
    }

    @Override
    protected void onDestroy() {
        Notify.detach(this);
        super.onDestroy();
    }
}

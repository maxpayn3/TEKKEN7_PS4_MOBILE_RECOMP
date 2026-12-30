// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Lets the player drag the touch buttons to where the thumbs are. It shows them as large as the game does. */
public final class PadEditActivity extends Activity {
    private TouchPadView pad;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        pad = new TouchPadView(this, state == null ? new Prefs(this).padLayout() : state.getString("layout", ""), true);
        FrameLayout all = new FrameLayout(this);
        all.setBackgroundColor(0xFF20251E);
        all.addView(pad, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView hint = new TextView(this);
        hint.setText("Drag a button to move it. The green one is chosen.");
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(14);
        tools.addView(hint);
        LinearLayout first = row(tools), second = row(tools);
        add(first, "Smaller", v -> pad.resizeChosen(1 / 1.1f));
        add(first, "Bigger", v -> pad.resizeChosen(1.1f));
        add(first, "Fainter", v -> pad.fade(-10));
        add(first, "Clearer", v -> pad.fade(10));
        add(second, "Reset", v -> pad.resetLayout());
        add(second, "Cancel", v -> finish());
        add(second, "Save", v -> {
            new Prefs(this).padLayout(pad.layoutText());
            finish();
        });
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        top.topMargin = Math.round(12 * getResources().getDisplayMetrics().density);
        all.addView(tools, top);
        setContentView(all);

        WindowManager.LayoutParams a = getWindow().getAttributes();
        a.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(a);
        getWindow().setDecorFitsSystemWindows(false);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsets.Type.systemBars());
        }
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        parent.addView(r);
        return r;
    }

    private void add(LinearLayout row, String label, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(onClick);
        row.addView(b);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("layout", pad.layoutText());
    }
}

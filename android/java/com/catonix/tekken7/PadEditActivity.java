// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Lets the player drag the touch buttons to where the thumbs are. It shows them as large as the game does. */
public final class PadEditActivity extends Activity {
    private TouchPadView pad;
    private Backdrop backdrop;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Prefs prefs = new Prefs(this);
        PadLayout.Kind kind = prefs.padKind();
        FrameLayout all = new FrameLayout(this);
        backdrop = new Backdrop(this);
        backdrop.show(Pictures.LAVA, false);
        all.addView(backdrop, whole());
        pad = new TouchPadView(this, kind, saved == null ? prefs.padLayout(kind) : saved.getString("layout", ""), true);
        all.addView(pad, whole());

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setGravity(Gravity.CENTER_HORIZONTAL);
        tools.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        tools.setBackground(new Ui.Glass(tools, backdrop, 24, 0xA81C1416));
        TextView hint = Ui.text(this, "Drag a button to move it. The green one is chosen.", 14, Ui.MEDIUM, Ui.WHITE);
        hint.setGravity(Gravity.CENTER_HORIZONTAL);
        tools.addView(hint);
        LinearLayout first = row(tools), second = row(tools);
        add(first, "Smaller", false, v -> pad.resizeChosen(1 / 1.1f));
        add(first, "Bigger", false, v -> pad.resizeChosen(1.1f));
        add(first, "Fainter", false, v -> pad.fade(-10));
        add(first, "Clearer", false, v -> pad.fade(10));
        add(second, "Reset", false, v -> pad.resetLayout());
        add(second, "Cancel", false, v -> finish());
        add(second, "Save", true, v -> {
            prefs.padLayout(kind, pad.layoutText());
            finish();
        });
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        top.topMargin = Ui.dp(this, 14);
        all.addView(tools, top);
        setContentView(all);
        Ui.immersive(this);
    }

    private static FrameLayout.LayoutParams whole() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, Ui.dp(this, 10), 0, 0);
        r.setGravity(Gravity.CENTER_HORIZONTAL);
        parent.addView(r);
        return r;
    }

    private void add(LinearLayout row, String label, boolean main, View.OnClickListener onClick) {
        TextView b = Ui.pill(this, label, main, onClick);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        row.addView(b, p);
    }

    @Override
    protected void onDestroy() {
        backdrop.close();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("layout", pad.layoutText());
    }
}

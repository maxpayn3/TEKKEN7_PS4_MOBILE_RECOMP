// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.function.IntConsumer;

/** A question or a list to choose from, in the launcher's look. */
final class Popup {
    private final Context c;
    private final Dialog dialog;
    private final LinearLayout box, body, buttons;
    private View first;

    Popup(Context c, String title) {
        this.c = c;
        dialog = new Dialog(c);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(c, 24), Ui.dp(c, 22), Ui.dp(c, 24), Ui.dp(c, 18));
        box.setBackground(Ui.fill(c, 0xFF1D1518, 26));
        TextView head = Ui.text(c, title, 21, Ui.BOLD, Ui.WHITE);
        head.setAccessibilityHeading(true);
        box.addView(head);
        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(c);
        scroll.addView(body);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        p.topMargin = Ui.dp(c, 12);
        box.addView(scroll, p);
        buttons = new LinearLayout(c);
        buttons.setGravity(Gravity.END);
        LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        b.topMargin = Ui.dp(c, 18);
        box.addView(buttons, b);
        // Weight only where the content is taller than the screen, see show.
        p.height = ViewGroup.LayoutParams.WRAP_CONTENT;
    }

    Popup message(String s) {
        TextView t = Ui.text(c, s, 15, Ui.MEDIUM, Ui.SOFT);
        t.setLineSpacing(0, 1.3f);
        body.addView(t);
        return this;
    }

    /** Rows to pick one from. A press picks and closes. */
    Popup choices(List<String> items, int chosen, IntConsumer pick) {
        for (int i = 0; i < items.size(); i++) {
            int index = i;
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Ui.dp(c, 50));
            row.setPadding(Ui.dp(c, 14), Ui.dp(c, 6), Ui.dp(c, 14), Ui.dp(c, 6));
            TextView t = Ui.text(c, items.get(i), 16, i == chosen ? Ui.SEMIBOLD : Ui.MEDIUM, Ui.WHITE);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (i == chosen) row.addView(Ui.iconView(c, "check", Ui.LIME, 22));
            Ui.interactive(row, 14, Ui.WHITE, 0);
            row.setSelected(i == chosen);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                pick.accept(index);
            });
            if (i == chosen) first = row;
            body.addView(row);
        }
        return this;
    }

    /** Buttons stand from left to right in the order they are added. The main one is white. */
    Popup button(String label, boolean main, Runnable action) {
        TextView b = Ui.pill(c, label, main, v -> {
            dialog.dismiss();
            if (action != null) action.run();
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = Ui.dp(c, 10);
        buttons.addView(b, p);
        if (main || first == null) first = b;
        return this;
    }

    Popup onClosed(Runnable r) {
        dialog.setOnDismissListener(d -> r.run());
        return this;
    }

    void show() {
        int most = c.getResources().getDisplayMetrics().heightPixels - Ui.dp(c, 40);
        int width = Math.min(Ui.dp(c, 520), c.getResources().getDisplayMetrics().widthPixels - Ui.dp(c, 48));
        box.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        boolean tall = box.getMeasuredHeight() > most;
        ViewGroup.LayoutParams p = ((View) body.getParent()).getLayoutParams();
        ((LinearLayout.LayoutParams) p).weight = tall ? 1 : 0;
        if (tall) p.height = 0;
        dialog.setContentView(box, new ViewGroup.LayoutParams(width, tall ? most : ViewGroup.LayoutParams.WRAP_CONTENT));
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(width, tall ? most : ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.62f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDecorFitsSystemWindows(false);
            // Not focusable while it comes up: otherwise Android's bars come back over the full screen.
            w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        if (first != null) first.setFocusedByDefault(true);
        dialog.show();
        if (w != null) {
            android.view.WindowInsetsController i = w.getInsetsController();
            if (i != null) i.hide(android.view.WindowInsets.Type.systemBars());
            w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
    }
}

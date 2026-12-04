package com.demo.kiosk;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 4-digit PIN keypad. Calls back when four digits are entered; the callback resets it when done. */
public final class PinPad {

    public interface Listener {
        void onPin(String pin, Runnable reset);
    }

    public final View view;
    private final StringBuilder pin = new StringBuilder();
    private boolean busy;

    public PinPad(BaseActivity a, final TextView dots, final Listener listener) {
        LinearLayout grid = a.vertical();
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "Clear", "0", "Delete"};
        for (int r = 0; r < 4; r++) {
            LinearLayout row = a.horizontal();
            for (int c = 0; c < 3; c++) {
                final String k = keys[r * 3 + c];
                boolean digit = k.length() == 1;
                TextView b = a.tv(k, digit ? 26 : 16, BaseActivity.INK, digit);
                b.setGravity(android.view.Gravity.CENTER);
                b.setBackground(a.pressableBordered(BaseActivity.WHITE, BaseActivity.LINE, 8));
                b.setClickable(true);
                b.setOnClickListener(v -> {
                    if (busy) return;
                    if (k.equals("Clear")) pin.setLength(0);
                    else if (k.equals("Delete")) {
                        if (pin.length() > 0) pin.deleteCharAt(pin.length() - 1);
                    } else if (pin.length() < 4) pin.append(k);
                    dots.setText(dots(pin.length()));
                    if (pin.length() == 4) {
                        busy = true;
                        listener.onPin(pin.toString(), () -> {
                            busy = false;
                            pin.setLength(0);
                            dots.setText(dots(0));
                        });
                    }
                });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, a.dp(64), 1);
                p.setMargins(a.dp(4), a.dp(4), a.dp(4), a.dp(4));
                row.addView(b, p);
            }
            grid.addView(row, new LinearLayout.LayoutParams(BaseActivity.MATCH, BaseActivity.WRAP));
        }
        view = grid;
    }

    public static String dots(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            if (i > 0) b.append("  ");
            b.append(i < n ? '●' : '○');
        }
        return b.toString();
    }
}

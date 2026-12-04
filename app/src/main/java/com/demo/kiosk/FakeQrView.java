package com.demo.kiosk;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.util.Random;

/** Draws a QR-looking pattern. It is random noise: not scannable and not payable. */
public class FakeQrView extends View {

    private static final int N = 25;
    private final boolean[][] m = new boolean[N][N];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public FakeQrView(Context c, long seed) {
        super(c);
        Random r = new Random(seed);
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) m[y][x] = r.nextInt(100) < 48;
        }
        finder(0, 0);
        finder(N - 7, 0);
        finder(0, N - 7);
        paint.setColor(0xFF111111);
    }

    private void finder(int ox, int oy) {
        for (int y = -1; y <= 7; y++) {
            for (int x = -1; x <= 7; x++) {
                int px = ox + x, py = oy + y;
                if (px < 0 || py < 0 || px >= N || py >= N) continue;
                boolean inside = x >= 0 && x <= 6 && y >= 0 && y <= 6;
                boolean border = x == 0 || x == 6 || y == 0 || y == 6;
                boolean core = x >= 2 && x <= 4 && y >= 2 && y <= 4;
                m[py][px] = inside && (border || core);
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = Math.min(getWidth(), getHeight());
        float cell = size / (N + 4);
        float off = cell * 2;
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (m[y][x]) {
                    canvas.drawRect(off + x * cell, off + y * cell, off + (x + 1) * cell, off + (y + 1) * cell, paint);
                }
            }
        }
    }
}

package dev.comics.core;

import java.util.ArrayDeque;

/** Операции пиксельного редактора. */
public final class Pixels {
    public static void dot(int[] a, int w, int h, int x, int y, int size, int color) {
        for (int j = y; j < y + size; j++)
            for (int i = x; i < x + size; i++)
                if (i >= 0 && j >= 0 && i < w && j < h) a[j * w + i] = color;
    }

    public static void line(int[] a, int w, int h, int x0, int y0, int x1, int y1, int size, int color) {
        int n = Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
        for (int i = 0; i <= n; i++)
            dot(a, w, h, x0 + Math.round((x1 - x0) * i / (float) n), y0 + Math.round((y1 - y0) * i / (float) n), size, color);
    }

    public static void fill(int[] a, int w, int h, int x, int y, int color) {
        int old = a[y * w + x];
        if (old == color) return;
        var queue = new ArrayDeque<Integer>();
        queue.add(y * w + x);
        while (!queue.isEmpty()) {
            int i = queue.poll();
            if (a[i] != old) continue;
            a[i] = color;
            if (i % w > 0) queue.add(i - 1);
            if (i % w < w - 1) queue.add(i + 1);
            if (i >= w) queue.add(i - w);
            if (i < w * (h - 1)) queue.add(i + w);
        }
    }

    /** Заготовка диалогового окна. */
    public static void window(int[] a, int w, int h) {
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int edge = Math.min(Math.min(x, y), Math.min(w - 1 - x, h - 1 - y));
                boolean corner = Math.min(x, w - 1 - x) + Math.min(y, h - 1 - y) < 2;
                a[y * w + x] = corner ? 0 : edge < 1 ? 0xFF000000 : edge < 3 ? 0xFF4A90E2 : edge < 4 ? 0xFF000000 : 0xFFFFFFFF;
            }
    }
}

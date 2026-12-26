package dev.comics.core;

import java.util.ArrayList;
import java.util.List;

public final class Model {
    public static final int PAGE_W = 1988, PAGE_H = 3075; // формат US comic, 300 dpi
    public static final int MARGIN = 70, GUTTER = 42, BORDER = 9;

    public static final class Panel {
        public final List<double[]> pts = new ArrayList<>();
        public int bg = 0xFFFFFFFF;
        public String image = "";          // имя файла из папки screenshots
        public double ix, iy, scale = 1;   // центр картинки и масштаб (в единицах страницы)
    }

    /** Облако, SFX или спрайт поверх панелей. */
    public static final class Item {
        public static final int ROUND = 0, THOUGHT = 1, SHOUT = 2, BOX = 3, SFX = 4, BURST = 5, SPRITE = 6;
        public int type, color = 0xFFFFFFFF;
        public double x, y, w, h, tailX, tailY, angle; // x, y — центр; хвост относительно центра
        public String text = "", image = "";

        public boolean hasTail() { return type == ROUND || type == THOUGHT || type == SHOUT; }
        public boolean isSfx() { return type == SFX || type == BURST; }
    }

    public static final class Page {
        public final List<Panel> panels = new ArrayList<>();
        public final List<Item> items = new ArrayList<>();
        public String background = "";
    }

    public static final class Project {
        public String id, name;
        public long created, edited;
        public final List<Page> pages = new ArrayList<>();
    }
}

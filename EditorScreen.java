package dev.comics.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.comics.core.*;
import dev.comics.core.Model.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.*;

public class EditorScreen extends Screen {
    private static final int LEFT = 90, RIGHT = 100, BOTTOM = 74;
    private static final int[] COLORS = {0, 0xFFFFFFFF, 0xFF1A1A1A, 0xFFE94F4F, 0xFFF5A623, 0xFFF8E45C,
            0xFF6CC24A, 0xFF4A90E2, 0xFF9B59B6, 0xFFF6C6D9, 0xFFBFD8E6}; // 0 = прозрачный
    private static final int[] SIZES = {1920, 2560, 3840};
    private static final String[] TABS = {"Фото", "Спрайты", "Облака"};
    private static final String[] DECOR = {"Речь", "Мысли", "Крик", "Рамка текста", "БАМ!", "БУМ!", "ХРЯСЬ!", "ПШШ...", "ТУК-ТУК"};

    private enum Drag { NONE, CUT, CORNER, EDGE, IMAGE, PANEL, GALLERY, ITEM, ITEM_SIZE, TAIL }

    private final Screen parent;
    private final Store store;
    private final Project project;
    private int pageIndex;
    private Shots shots;
    private Tex canvas;
    private final Tex[] icons = new Tex[Templates.COUNT];
    private final Deque<byte[]> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private boolean knife, dirty = true, changed;
    private int panelSel = -1, size = 2, galleryScroll, templateScroll, tab;
    private Item item; // выбранное облако, SFX или спрайт
    private EditBox textBox;
    private int cx, cy, cw, ch;
    private Drag drag = Drag.NONE;
    private int handle, dragged;
    private double startX, startY, lastX, lastY;
    private byte[] beforeDrag;
    private String message = "";

    EditorScreen(Screen parent, Store store, Project project, int pageIndex) {
        super(Component.literal("Редактор комикса"));
        this.parent = parent;
        this.store = store;
        this.project = project;
        this.pageIndex = pageIndex;
    }

    private Page page() { return project.pages.get(pageIndex); }

    private Panel panel() {
        return panelSel >= 0 && panelSel < page().panels.size() ? page().panels.get(panelSel) : null;
    }

    @Override
    protected void init() {
        if (shots == null) shots = new Shots();
        ch = height - BOTTOM - 8;
        cw = ch * Model.PAGE_W / Model.PAGE_H;
        if (cw > width - LEFT - RIGHT - 8) {
            cw = width - LEFT - RIGHT - 8;
            ch = cw * Model.PAGE_H / Model.PAGE_W;
        }
        cx = LEFT + (width - LEFT - RIGHT - cw) / 2;
        cy = 4;
        dirty = true;

        int y = height - 68, x = 4;
        x = button(knife ? "[Нож]" : "Нож", x, y, 40, () -> { knife = true; panelSel = -1; item = null; });
        x = button(knife ? "Рука" : "[Рука]", x, y, 44, () -> knife = false);
        x = button("Отмена", x, y, 46, () -> history(undo, redo));
        x = button("Повтор", x, y, 46, () -> history(redo, undo));
        x = button("<", x, y, 16, () -> turn(-1));
        x = button((pageIndex + 1) + "/" + project.pages.size(), x, y, 34, () -> { });
        x = button(">", x, y, 16, () -> turn(1));
        button("Назад", x, y, 40, this::onClose);
        y += 22;
        x = 4;
        x = button("Рамка+", x, y, 44, () -> grow(1.08));
        x = button("Рамка−", x, y, 44, () -> grow(1 / 1.08));
        x = button("Удалить", x, y, 48, this::delete);
        x = button("Без фона", x, y, 52, () -> { if (!page().background.isEmpty()) { remember(); page().background = ""; } });
        x = button("Пиксели", x, y, 48, () -> {
            byte[] snapshot = Store.snapshot(page());
            minecraft.gui.setScreen(new PixelScreen(this, snapshot));
        });
        x = button(SIZES[size] == 3840 ? "4K" : SIZES[size] + "p", x, y, 36, () -> size = (size + 1) % SIZES.length);
        x = button("PNG", x, y, 30, this::export);
        button("Сохранить", x, y, 58, this::save);

        for (int i = 0; i < TABS.length; i++) {
            int t = i;
            button(tab == i ? "•" + "ФСО".charAt(i) : "" + "ФСО".charAt(i), width - RIGHT + 4 + i * 31, 2, 30,
                    () -> { tab = t; galleryScroll = 0; });
        }

        textBox = null;
        if (item != null) {
            textBox = new EditBox(font, 186, height - 21, width - 190, 18, Component.literal("Текст"));
            textBox.setMaxLength(160);
            textBox.setValue(item.text);
            Item target = item;
            textBox.setResponder(v -> {
                if (v.equals(target.text)) return;
                target.text = v;
                changed = dirty = true;
            });
            addRenderableWidget(textBox);
        }
    }

    private int button(String text, int x, int y, int w, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(text), b -> {
            action.run();
            dirty = true;
            if (minecraft.gui.screen() == this) rebuildWidgets();
        }).bounds(x, y, w, 20).build());
        return x + w + 2;
    }

    private void remember() { push(Store.snapshot(page())); }

    private void push(byte[] state) {
        undo.push(state);
        if (undo.size() > 60) undo.removeLast();
        redo.clear();
        changed = true;
    }

    private void history(Deque<byte[]> from, Deque<byte[]> to) {
        if (from.isEmpty()) return;
        to.push(Store.snapshot(page()));
        project.pages.set(pageIndex, Store.restore(from.pop()));
        panelSel = -1;
        item = null;
        changed = dirty = true;
    }

    private void turn(int step) {
        int next = Math.max(0, Math.min(project.pages.size() - 1, pageIndex + step));
        if (next == pageIndex) return;
        pageIndex = next;
        panelSel = -1;
        item = null;
        undo.clear();
        redo.clear();
    }

    private void grow(double k) {
        if (item != null) {
            remember();
            resize(item, k);
        } else if (panel() != null) {
            remember();
            Panel p = panel();
            Geometry.scale(p, k);
            page().panels.remove(p); // увеличенная панель оказывается поверх соседних
            page().panels.add(p);
            panelSel = page().panels.size() - 1;
        } else message = "Сначала выберите панель «Рукой»";
        dirty = true;
    }

    private static void resize(Item t, double k) {
        k = Math.max(60 / Math.min(t.w, t.h), Math.min(k, 3000 / Math.max(t.w, t.h)));
        t.w *= k;
        t.h *= k;
    }

    private void delete() {
        if (item != null) {
            remember();
            page().items.remove(item);
            item = null;
        } else if (panel() != null) {
            remember();
            if (!panel().image.isEmpty()) panel().image = "";
            else {
                page().panels.remove(panelSel);
                panelSel = -1;
            }
        }
        dirty = true;
    }

    private boolean save() {
        if (changed) project.edited = System.currentTimeMillis();
        try {
            store.save(project);
            changed = false;
            message = "Проект сохранён";
            return true;
        } catch (IOException e) {
            message = "Ошибка: " + e.getMessage();
            return false;
        }
    }

    private void export() {
        int h = SIZES[size], w = Math.round(h * (float) Model.PAGE_W / Model.PAGE_H);
        int[] px = Renderer.render(page(), w, h, shots::get, -1);
        String stamp = new SimpleDateFormat("yyyy-MM-dd_HH.mm.ss_SSS").format(new Date());
        Path file = shots.dir.resolve("comic_" + stamp + ".png");
        try (NativeImage img = new NativeImage(w, h, false)) {
            Files.createDirectories(shots.dir);
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++) img.setPixel(x, y, px[y * w + x]);
            img.writeToFile(file);
            message = "screenshots/" + file.getFileName();
        } catch (IOException e) {
            message = "Ошибка экспорта: " + e.getMessage();
        }
    }

    // ---------- отрисовка ----------

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xFF202228);
        drawCanvas(g);
        drawTemplates(g);
        drawGallery(g);
        for (int i = 0; i < COLORS.length; i++) {
            g.fill(4 + i * 16, height - 20, 18 + i * 16, height - 6, 0xFF808080);
            g.fill(5 + i * 16, height - 19, 17 + i * 16, height - 7, COLORS[i] == 0 ? 0xFF555555 : COLORS[i]);
        }
        g.text(font, Component.literal("×"), 8, height - 17, 0xFFFFFFFF, false);
        if (item == null) g.text(font, Component.literal(message), 186, height - 17, 0xFFB0FFB0, false);

        if (!knife && item != null) {
            dot(g, item.x + item.w / 2, item.y + item.h / 2, 0xFF2E9BFF);
            dot(g, item.x - item.w / 2, item.y - item.h / 2, 0xFF2E9BFF);
            if (item.hasTail()) dot(g, item.x + item.tailX, item.y + item.tailY, 0xFFFFD400);
        } else if (!knife && panel() != null) {
            for (double[] v : panel().pts) dot(g, v[0], v[1], 0xFFFF2E93);
        }
        if (drag == Drag.CUT) {
            double[] line = cutLine(px(mx), py(my));
            int x0 = sx(line[0]), y0 = sy(line[1]), x1 = sx(line[2]), y1 = sy(line[3]);
            int steps = Math.max(1, (int) Math.hypot(x1 - x0, y1 - y0));
            for (int i = 0; i <= steps; i++) {
                int x = x0 + (x1 - x0) * i / steps, y = y0 + (y1 - y0) * i / steps;
                g.fill(x, y, x + 1, y + 1, 0xFFFF2E93);
            }
        }
        super.extractRenderState(g, mx, my, delta);
        if (drag == Drag.GALLERY) {
            if (tab == 2) g.text(font, Component.literal(DECOR[dragged]), mx, my, 0xFFFF2E93, true);
            else {
                Tex t = shots.thumb(files().get(dragged));
                if (t != null) t.draw(g, mx - 25, my - 15, 50, Math.min(50, 50 * t.h / t.w));
            }
        }
    }

    private void dot(GuiGraphicsExtractor g, double x, double y, int color) {
        g.fill(sx(x) - 3, sy(y) - 3, sx(x) + 3, sy(y) + 3, color);
    }

    private void drawCanvas(GuiGraphicsExtractor g) {
        double scale = minecraft.getWindow().getGuiScale();
        int w = Math.max(1, (int) (cw * scale)), h = Math.max(1, (int) (ch * scale));
        boolean fresh = canvas == null || canvas.w != w || canvas.h != h;
        if (fresh || dirty) {
            int[] px = Renderer.render(page(), w, h, shots::get, knife || item != null ? -1 : panelSel);
            if (fresh) {
                if (canvas != null) canvas.close();
                canvas = new Tex(w, h, px);
            } else canvas.update(px);
            dirty = false;
        }
        canvas.draw(g, cx, cy, cw, ch);
    }

    private void drawTemplates(GuiGraphicsExtractor g) {
        g.fill(0, 0, LEFT, height - BOTTOM, 0xFF2C2F38);
        g.enableScissor(0, 0, LEFT, height - BOTTOM);
        for (int i = 0; i < Templates.COUNT; i++) {
            if (icons[i] == null) icons[i] = new Tex(120, 186, Renderer.render(Templates.create(i), 120, 186, n -> null, -1));
            icons[i].draw(g, 5 + i % 2 * 43, 6 + i / 2 * 63 - templateScroll, 37, 57);
        }
        g.disableScissor();
    }

    private List<String> files() { return tab == 1 ? shots.sprites : shots.names; }

    private void drawGallery(GuiGraphicsExtractor g) {
        int left = width - RIGHT;
        g.fill(left, 0, width, height - BOTTOM, 0xFF2C2F38);
        g.enableScissor(left, 24, width, height - BOTTOM);
        if (tab == 2) {
            for (int i = 0; i < DECOR.length; i++) {
                int y = 26 + i * 22 - galleryScroll;
                g.fill(left + 4, y, width - 4, y + 19, 0xFF454A57);
                g.text(font, Component.literal(DECOR[i]), left + 8, y + 6, 0xFFFFFFFF, false);
            }
        } else {
            if (files().isEmpty()) g.text(font, Component.literal("Пусто"), left + 6, 30, 0xFFCCCCCC, false);
            boolean loaded = false;
            for (int i = 0; i < files().size(); i++) {
                int y = 26 + i * 56 - galleryScroll;
                if (y + 52 < 24 || y > height - BOTTOM) continue;
                String name = files().get(i);
                if (!shots.hasThumb(name)) {
                    if (loaded) continue;
                    loaded = true;
                }
                Tex t = shots.thumb(name);
                if (t != null) t.draw(g, left + 4, y, RIGHT - 8, Math.min(52, (RIGHT - 8) * t.h / t.w));
            }
        }
        g.disableScissor();
    }

    // ---------- ввод ----------

    private int sx(double px) { return cx + (int) Math.round(px * cw / Model.PAGE_W); }
    private int sy(double py) { return cy + (int) Math.round(py * ch / Model.PAGE_H); }
    private double px(double x) { return (x - cx) * Model.PAGE_W / cw; }
    private double py(double y) { return (y - cy) * Model.PAGE_H / ch; }

    private int panelAt(double x, double y) {
        for (int i = page().panels.size() - 1; i >= 0; i--)
            if (Geometry.contains(page().panels.get(i).pts, x, y)) return i;
        return -1;
    }

    private static double segment(double x, double y, double[] a, double[] b) {
        double dx = b[0] - a[0], dy = b[1] - a[1];
        double t = Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / Math.max(1e-6, dx * dx + dy * dy)));
        return Math.hypot(x - a[0] - dx * t, y - a[1] - dy * t);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double x = event.x(), y = event.y();
        if (super.mouseClicked(event, doubleClick)) return true;

        if (y >= height - 20 && x >= 4 && x < 4 + COLORS.length * 16) {
            int color = COLORS[(int) (x - 4) / 16];
            if (item != null && color != 0) { remember(); item.color = color; }
            else if (item == null && panel() != null) { remember(); panel().bg = color; }
            dirty = true;
            return true;
        }
        if (y >= height - BOTTOM) return false;
        if (x < LEFT) {
            int i = ((int) y - 6 + templateScroll) / 63 * 2 + (x < 46 ? 0 : 1);
            if (i >= 0 && i < Templates.COUNT) applyTemplate(i);
            return true;
        }
        if (x >= width - RIGHT) {
            int i = ((int) y - 26 + galleryScroll) / (tab == 2 ? 22 : 56);
            if (y >= 26 && i >= 0 && i < (tab == 2 ? DECOR.length : files().size())) {
                drag = Drag.GALLERY;
                dragged = i;
            }
            return true;
        }

        startX = lastX = px(x);
        startY = lastY = py(y);
        if (knife) {
            drag = Drag.CUT;
            return true;
        }
        beforeDrag = Store.snapshot(page());
        double reach = 7.0 * Model.PAGE_W / cw;
        if (item != null) {
            if (item.hasTail() && Math.hypot(startX - item.x - item.tailX, startY - item.y - item.tailY) < reach)
                return begin(Drag.TAIL);
            if (Math.hypot(startX - item.x - item.w / 2, startY - item.y - item.h / 2) < reach) return begin(Drag.ITEM_SIZE);
        }
        for (int i = page().items.size() - 1; i >= 0; i--) {
            Item t = page().items.get(i);
            if (Math.abs(startX - t.x) <= t.w / 2 && Math.abs(startY - t.y) <= t.h / 2) {
                item = t;
                panelSel = -1;
                begin(Drag.ITEM);
                rebuildWidgets();
                return true;
            }
        }
        boolean hadItem = item != null;
        item = null;
        if (hadItem) rebuildWidgets();
        dirty = true;
        if (panel() != null) { // сначала углы и стороны уже выбранной панели
            List<double[]> pts = panel().pts;
            for (int i = 0; i < pts.size(); i++)
                if (Math.hypot(pts.get(i)[0] - startX, pts.get(i)[1] - startY) < reach) {
                    handle = i;
                    return begin(Drag.CORNER);
                }
            for (int i = 0; i < pts.size(); i++)
                if (segment(startX, startY, pts.get(i), pts.get((i + 1) % pts.size())) < reach * 0.8) {
                    handle = i;
                    return begin(Drag.EDGE);
                }
        }
        panelSel = panelAt(startX, startY);
        if (panel() != null) begin(panel().image.isEmpty() || event.hasShiftDown() ? Drag.PANEL : Drag.IMAGE);
        return true;
    }

    private boolean begin(Drag type) {
        drag = type;
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (drag == Drag.NONE) return super.mouseDragged(event, dx, dy);
        if (drag == Drag.CUT || drag == Drag.GALLERY) return true;
        double x = px(event.x()), y = py(event.y()), mx = x - lastX, my = y - lastY;
        lastX = x;
        lastY = y;
        dirty = true;
        if (drag == Drag.ITEM) {
            item.x += mx;
            item.y += my;
        } else if (drag == Drag.ITEM_SIZE) { // левый верхний угол остаётся на месте
            double left = item.x - item.w / 2, top = item.y - item.h / 2;
            item.w = Math.max(80, x - left);
            item.h = Math.max(60, y - top);
            item.x = left + item.w / 2;
            item.y = top + item.h / 2;
        } else if (drag == Drag.TAIL) {
            item.tailX = x - item.x;
            item.tailY = y - item.y;
        } else {
            Panel p = panel();
            if (p == null) return true;
            if (drag == Drag.IMAGE || drag == Drag.PANEL) {
                p.ix += mx;
                p.iy += my;
                if (drag == Drag.PANEL) for (double[] v : p.pts) { v[0] += mx; v[1] += my; }
            } else {
                List<double[]> before = p.pts.stream().map(double[]::clone).toList();
                int n = p.pts.size();
                double[] a = p.pts.get(handle), b = p.pts.get((handle + 1) % n);
                if (drag == Drag.CORNER) {
                    a[0] += mx;
                    a[1] += my;
                } else { // сторона двигается по своей нормали
                    double len = Math.max(1, Math.hypot(b[0] - a[0], b[1] - a[1]));
                    double nx = -(b[1] - a[1]) / len, ny = (b[0] - a[0]) / len, d = mx * nx + my * ny;
                    a[0] += nx * d; a[1] += ny * d;
                    b[0] += nx * d; b[1] += ny * d;
                }
                if (!Geometry.simple(p.pts) || Geometry.area(p.pts) < 4000) {
                    p.pts.clear();
                    p.pts.addAll(before);
                }
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        Drag done = drag;
        drag = Drag.NONE;
        if (done == Drag.NONE) return super.mouseReleased(event);
        double x = px(event.x()), y = py(event.y());
        if (done == Drag.CUT) cut(x, y);
        else if (done == Drag.GALLERY) drop(event, x, y);
        else if (x != startX || y != startY) push(beforeDrag);
        dirty = true;
        return true;
    }

    private void drop(MouseButtonEvent event, double x, double y) {
        if (event.x() < cx || event.x() >= cx + cw || event.y() < cy || event.y() >= cy + ch) return;
        knife = false;
        if (tab == 2) {
            remember();
            item = decor(dragged, x, y);
            page().items.add(item);
            panelSel = -1;
        } else {
            String name = files().get(dragged);
            var img = shots.get(name);
            if (img == null) return;
            int i = panelAt(x, y);
            boolean sprite = tab == 1, shift = event.hasShiftDown();
            remember();
            if (sprite && !shift) { // спрайт кладётся поверх
                item = new Item();
                item.type = Item.SPRITE;
                item.image = name;
                item.x = x; item.y = y;
                item.w = 800;
                item.h = 800.0 * img.h() / img.w();
                page().items.add(item);
                panelSel = -1;
            } else if (i < 0 || (!sprite && shift)) { // на поля или с Shift — фон страницы
                page().background = name;
                message = "Фон страницы. Цвет «×» делает панель прозрачной";
            } else {
                Renderer.place(page().panels.get(i), name, img.w(), img.h());
                panelSel = i;
                item = null;
            }
        }
        rebuildWidgets();
        if (textBox != null) setFocused(textBox);
    }

    private static Item decor(int id, double x, double y) {
        Item t = new Item();
        t.x = x; t.y = y;
        if (id < 4) {
            t.type = id; // ROUND, THOUGHT, SHOUT, BOX
            t.w = 700;
            t.h = id == Item.BOX ? 240 : 430;
            t.tailX = -150;
            t.tailY = 380;
            t.text = "Текст";
        } else {
            t.type = id == 4 || id == 5 ? Item.BURST : Item.SFX;
            t.w = 800;
            t.h = t.type == Item.BURST ? 560 : 260;
            t.text = DECOR[id];
            t.color = t.type == Item.BURST ? 0xFFF8E45C : id == 7 ? 0xFF4A90E2 : 0xFFF5A623;
            t.angle = id == 7 ? 0.1 : -0.18;
        }
        return t;
    }

    /** Линия разреза: угол любой; почти ровные выравниваются, концы притягиваются к углам панели. */
    private double[] cutLine(double x, double y) {
        double x0 = startX, y0 = startY, x1 = x, y1 = y;
        Panel target = null;
        int i = panelAt((x0 + x1) / 2, (y0 + y1) / 2);
        if (i >= 0) target = page().panels.get(i);
        if (target != null)
            for (double[] v : target.pts) {
                if (Math.hypot(v[0] - x0, v[1] - y0) < 90) { x0 = v[0]; y0 = v[1]; }
                if (Math.hypot(v[0] - x1, v[1] - y1) < 90) { x1 = v[0]; y1 = v[1]; }
            }
        double angle = Math.toDegrees(Math.atan2(Math.abs(y1 - y0), Math.abs(x1 - x0)));
        if (angle < 5) y0 = y1 = (y0 + y1) / 2;
        if (angle > 85) x0 = x1 = (x0 + x1) / 2;
        return new double[]{x0, y0, x1, y1};
    }

    private void cut(double x, double y) {
        if (Math.hypot(x - startX, y - startY) < 40) return;
        double[] l = cutLine(x, y);
        int i = panelAt((startX + x) / 2, (startY + y) / 2);
        if (i < 0) return;
        List<Panel> parts = Geometry.cut(page().panels.get(i), l[0], l[1], l[2], l[3], Model.GUTTER);
        if (parts == null) return;
        remember();
        page().panels.remove(i);
        page().panels.addAll(i, parts);
    }

    private void applyTemplate(int id) {
        remember();
        Page next = Templates.create(id);
        next.items.addAll(page().items);
        next.background = page().background;
        int k = 0;
        for (Panel old : page().panels) {
            var img = old.image.isEmpty() ? null : shots.get(old.image);
            if (img != null && k < next.panels.size())
                Renderer.place(next.panels.get(k++), old.image, img.w(), img.h());
        }
        project.pages.set(pageIndex, next);
        panelSel = -1;
        item = null;
        dirty = true;
        rebuildWidgets();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double sy) {
        if (x < LEFT) {
            int max = Math.max(0, (Templates.COUNT + 1) / 2 * 63 - (height - BOTTOM));
            templateScroll = Math.max(0, Math.min(max, templateScroll - (int) (sy * 24)));
        } else if (x >= width - RIGHT) {
            int total = tab == 2 ? DECOR.length * 22 + 26 : files().size() * 56 + 26;
            galleryScroll = Math.max(0, Math.min(Math.max(0, total - (height - BOTTOM)), galleryScroll - (int) (sy * 28)));
        } else if (!knife && item != null) {
            remember();
            resize(item, Math.pow(1.08, sy));
        } else if (!knife && panel() != null) {
            // колесо меняет картинку, а у пустой панели саму рамку
            if (panel().image.isEmpty()) grow(Math.pow(1.05, sy));
            else {
                remember();
                panel().scale = Math.max(0.05, Math.min(60, panel().scale * Math.pow(1.08, sy)));
            }
        }
        dirty = true;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        boolean typing = getFocused() == textBox && textBox != null;
        if (event.hasControlDown() && event.key() == InputConstants.KEY_S) save();
        else if (typing) return super.keyPressed(event);
        else if (event.hasControlDown() && event.key() == InputConstants.KEY_Z) { history(undo, redo); rebuildWidgets(); }
        else if (event.hasControlDown() && event.key() == InputConstants.KEY_Y) { history(redo, undo); rebuildWidgets(); }
        else if (event.key() == InputConstants.KEY_DELETE) { delete(); rebuildWidgets(); }
        else return super.keyPressed(event);
        dirty = true;
        return true;
    }

    @Override
    public void onClose() {
        if (changed && !save()) return;
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void removed() {
        if (canvas != null) canvas.close();
        canvas = null;
        for (int i = 0; i < icons.length; i++) {
            if (icons[i] != null) icons[i].close();
            icons[i] = null;
        }
        if (shots != null) shots.close();
        shots = null; // при возврате список спрайтов перечитается
        super.removed();
    }
}

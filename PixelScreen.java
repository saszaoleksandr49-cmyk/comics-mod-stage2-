package dev.comics.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.comics.core.*;
import dev.comics.core.Renderer.Img;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

/** Пиксельный редактор спрайтов и диалоговых окон. */
public class PixelScreen extends Screen {
    private static final int[][] SIZES = {{32, 32}, {64, 32}, {96, 48}, {128, 64}, {64, 96}};
    private static final int[] COLORS = {0xFF000000, 0xFFFFFFFF, 0xFF7F7F7F, 0xFFC3C3C3, 0xFFE94F4F, 0xFF8B1E1E,
            0xFFF5A623, 0xFFF8E45C, 0xFF6CC24A, 0xFF2E6B30, 0xFF4A90E2, 0xFF1F3A73, 0xFF9B59B6, 0xFFF6C6D9, 0xFF8B5A2B, 0xFFF1C9A0};
    private static final String[] TOOLS = {"Кисть", "Ластик", "Заливка", "Пипетка"};

    private final Screen parent;
    private final byte[] pageState;
    private int w = 96, h = 48, sizeIndex = 2, tool, brush = 1, color = 0xFF000000, backIndex, openIndex = -1;
    private int[] pixels = new int[96 * 48];
    private final Deque<int[]> undo = new ArrayDeque<>();
    private Shots shots;
    private Img back;          // подложка под рисунок
    private boolean bake, dirty = true, drawing, erasing;
    private String name = "window1", message = "";
    private Tex view;
    private int vx, vy, vw, vh, lastX, lastY;
    private EditBox nameBox;

    PixelScreen(Screen parent, byte[] pageState) {
        super(Component.literal("Пиксели"));
        this.parent = parent;
        this.pageState = pageState;
    }

    @Override
    protected void init() {
        if (shots == null) shots = new Shots();
        double zoom = Math.min((width - 100.0) / w, (height - 56.0) / h);
        vw = (int) (w * zoom);
        vh = (int) (h * zoom);
        vx = 94 + (width - 98 - vw) / 2;
        vy = 4 + (height - 56 - vh) / 2;
        dirty = true;

        for (int i = 0; i < TOOLS.length; i++) {
            int t = i;
            button((tool == i ? "• " : "") + TOOLS[i], 4, 4 + i * 21, 84, () -> tool = t);
        }
        button("Толщина: " + brush, 4, 88, 84, () -> brush = brush % 4 + 1);
        button("Холст " + w + "×" + h, 4, 109, 84, this::nextSize);
        button("Окно диалога", 4, 130, 84, () -> { keep(); Pixels.window(pixels, w, h); });
        button("Очистить", 4, 151, 84, () -> { keep(); Arrays.fill(pixels, 0); });
        button("Подложка: " + (backIndex == 0 ? "нет" : backIndex == 1 ? "лист" : "фото " + (backIndex - 1)),
                4, 172, 84, this::nextBack);
        button(bake ? "С фоном: да" : "С фоном: нет", 4, 193, 84, () -> bake = !bake);

        nameBox = new EditBox(font, 94, height - 24, 100, 18, Component.literal("Имя спрайта"));
        nameBox.setMaxLength(32);
        nameBox.setValue(name);
        nameBox.setResponder(v -> name = v);
        addRenderableWidget(nameBox);
        button("Сохранить", 198, height - 25, 64, this::save);
        button("Открыть", 264, height - 25, 54, this::open);
        button("Назад", 320, height - 25, 40, this::onClose);
    }

    private void button(String text, int x, int y, int bw, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(text), b -> {
            action.run();
            if (minecraft.gui.screen() == this) rebuildWidgets();
        }).bounds(x, y, bw, 20).build());
    }

    private void keep() {
        undo.push(pixels.clone());
        if (undo.size() > 50) undo.removeLast();
    }

    private void resizeTo(int nw, int nh) {
        int[] next = new int[nw * nh];
        for (int y = 0; y < Math.min(h, nh); y++) System.arraycopy(pixels, y * w, next, y * nw, Math.min(w, nw));
        w = nw;
        h = nh;
        pixels = next;
        undo.clear();
    }

    private void nextSize() {
        sizeIndex = (sizeIndex + 1) % SIZES.length;
        resizeTo(SIZES[sizeIndex][0], SIZES[sizeIndex][1]);
    }

    private void nextBack() {
        backIndex = (backIndex + 1) % (2 + shots.names.size());
        if (backIndex == 0) back = null;
        else if (backIndex == 1)
            back = new Img(400, 619, Renderer.render(Store.restore(pageState), 400, 619, shots::get, -1));
        else back = shots.get(shots.names.get(backIndex - 2));
    }

    private int backAt(int x, int y, int tw, int th) { // подложка заполняет холст целиком
        double k = Math.max((double) tw / back.w(), (double) th / back.h());
        int u = (int) ((x + 0.5 - tw / 2.0) / k + back.w() / 2.0), v = (int) ((y + 0.5 - th / 2.0) / k + back.h() / 2.0);
        return back.argb()[Math.max(0, Math.min(back.h() - 1, v)) * back.w() + Math.max(0, Math.min(back.w() - 1, u))];
    }

    private void save() {
        String file = name.strip().replaceAll("[^\\p{L}\\p{N}_ -]", "");
        if (file.isEmpty()) {
            message = "Введите имя";
            return;
        }
        int k = bake && back != null ? 8 : 1; // с фоном сохраняем крупнее, чтобы фото не стало мозаикой
        try (NativeImage img = new NativeImage(w * k, h * k, false)) {
            Files.createDirectories(shots.spriteDir);
            for (int y = 0; y < h * k; y++)
                for (int x = 0; x < w * k; x++) {
                    int c = pixels[y / k * w + x / k];
                    if (c == 0 && k > 1) c = backAt(x, y, w * k, h * k);
                    img.setPixel(x, y, c);
                }
            img.writeToFile(shots.spriteDir.resolve(file + ".png"));
            message = "Сохранено: вкладка «С» в редакторе";
            shots.close();
            shots = new Shots();
        } catch (IOException e) {
            message = "Ошибка: " + e.getMessage();
        }
    }

    private void open() {
        if (shots.sprites.isEmpty()) {
            message = "Спрайтов пока нет";
            return;
        }
        openIndex = (openIndex + 1) % shots.sprites.size();
        String key = shots.sprites.get(openIndex);
        Img img = shots.get(key);
        if (img == null || img.w() > 256 || img.h() > 256) {
            message = "Этот спрайт с фоном: править нельзя";
            return;
        }
        w = img.w();
        h = img.h();
        pixels = img.argb().clone();
        name = key.substring(7, key.length() - 4);
        undo.clear();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xFF202228);
        if (view == null || view.w != vw || view.h != vh || dirty) {
            int[] out = new int[vw * vh];
            for (int y = 0; y < vh; y++)
                for (int x = 0; x < vw; x++) {
                    int c = pixels[y * h / vh * w + x * w / vw];
                    if (c == 0) c = back != null ? backAt(x, y, vw, vh)
                            : ((x * w / vw + y * h / vh) % 2 == 0 ? 0xFFBBBBBB : 0xFF999999);
                    out[y * vw + x] = c;
                }
            if (view != null && (view.w != vw || view.h != vh)) {
                view.close();
                view = null;
            }
            if (view == null) view = new Tex(vw, vh, out);
            else view.update(out);
            dirty = false;
        }
        view.draw(g, vx, vy, vw, vh);
        for (int i = 0; i < COLORS.length; i++) {
            int x = 94 + i * 15, y = height - 45;
            g.fill(x, y, x + 14, y + 14, COLORS[i] == color ? 0xFFFF2E93 : 0xFF606060);
            g.fill(x + 2, y + 2, x + 12, y + 12, COLORS[i]);
        }
        g.text(font, Component.literal(message), 94, height - 56, 0xFFB0FFB0, false);
        super.extractRenderState(g, mx, my, delta);
    }

    private int cellX(double x) { return (int) Math.floor((x - vx) * w / vw); }
    private int cellY(double y) { return (int) Math.floor((y - vy) * h / vh); }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        double mx = event.x(), my = event.y();
        if (my >= height - 45 && my < height - 31 && mx >= 94 && mx < 94 + COLORS.length * 15) {
            color = COLORS[(int) (mx - 94) / 15];
            return true;
        }
        int x = cellX(mx), y = cellY(my);
        if (x < 0 || y < 0 || x >= w || y >= h) return false;
        setFocused(null);
        erasing = event.button() == InputConstants.MOUSE_BUTTON_RIGHT || tool == 1;
        if (tool == 3 && !erasing) {
            if (pixels[y * w + x] != 0) color = pixels[y * w + x];
            tool = 0;
            rebuildWidgets();
            return true;
        }
        keep();
        if (tool == 2 && !erasing) Pixels.fill(pixels, w, h, x, y, color);
        else {
            Pixels.dot(pixels, w, h, x, y, brush, erasing ? 0 : color);
            drawing = true;
            lastX = x;
            lastY = y;
        }
        dirty = true;
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!drawing) return super.mouseDragged(event, dx, dy);
        int x = cellX(event.x()), y = cellY(event.y());
        Pixels.line(pixels, w, h, lastX, lastY, x, y, brush, erasing ? 0 : color);
        lastX = x;
        lastY = y;
        dirty = true;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        drawing = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (getFocused() != nameBox && event.hasControlDown() && event.key() == InputConstants.KEY_Z && !undo.isEmpty()) {
            pixels = undo.pop();
            dirty = true;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void removed() {
        if (view != null) view.close();
        view = null;
        shots.close();
        super.removed();
    }
}

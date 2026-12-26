package dev.comics.core;

import dev.comics.core.Model.Item;
import dev.comics.core.Renderer.Img;
import java.util.List;
import java.util.function.Function;

/** Рисует облака, SFX и спрайты. Всё считается в единицах страницы. */
final class Decor {
    private static final double EDGE = 10;

    private interface Shade { int at(double x, double y, int under); }

    private static void area(int[] out, int w, int h, double s, double x0, double y0, double x1, double y1, Shade f) {
        for (int y = Math.max(0, (int) (y0 * s)); y < Math.min(h, (int) Math.ceil(y1 * s)); y++)
            for (int x = Math.max(0, (int) (x0 * s)); x < Math.min(w, (int) Math.ceil(x1 * s)); x++)
                out[y * w + x] = f.at((x + 0.5) / s, (y + 0.5) / s, out[y * w + x]);
    }

    static void draw(int[] out, int w, int h, double s, Item t, Function<String, Img> images) {
        double rx = t.w / 2, ry = t.h / 2;
        if (t.type == Item.SPRITE) {
            Img im = images.apply(t.image);
            if (im != null)
                area(out, w, h, s, t.x - rx, t.y - ry, t.x + rx, t.y + ry, (x, y, under) -> Renderer.over(under,
                        Renderer.pick(im, (x - t.x + rx) / t.w * im.w(), (y - t.y + ry) / t.h * im.h(), true)));
        } else if (t.type != Item.SFX) {
            double reach = Math.max(rx, ry) * 1.3 + Math.hypot(t.tailX, t.tailY) + 40;
            area(out, w, h, s, t.x - reach, t.y - reach, t.x + reach, t.y + reach, (x, y, under) -> {
                double px = x - t.x, py = y - t.y;
                if (inside(t, px, py, 0)) return t.color;
                return inside(t, px, py, EDGE) ? 0xFF000000 : under;
            });
        }
        if (t.text.isBlank()) return;
        if (t.isSfx()) {
            String line = t.text.strip();
            double room = t.type == Item.BURST ? 0.65 : 1;
            double k = Math.min(t.w * room / Math.max(1, Text.width(line)), t.h * room / Text.HEIGHT);
            text(out, w, h, s, t, List.of(line), k, t.type == Item.SFX ? t.color : 0xFFE5262E, true);
        } else {
            boolean flat = t.type == Item.BOX || t.type == Item.SPRITE;
            double bw = t.w * (flat ? 0.86 : 0.7), bh = t.h * (flat ? 0.8 : 0.62);
            double k = 1.8;
            List<String> lines = Text.wrap(t.text, (int) (bw / k));
            while (k > 0.3 && lines.size() * Text.HEIGHT * k > bh) {
                k -= 0.08;
                lines = Text.wrap(t.text, (int) (bw / k));
            }
            for (String l : lines) k = Math.min(k, bw / Math.max(1, Text.width(l)));
            text(out, w, h, s, t, lines, k, 0xFF000000, false);
        }
    }

    private static void text(int[] out, int w, int h, double s, Item t, List<String> lines, double k, int color, boolean outline) {
        double cos = Math.cos(t.angle), sin = Math.sin(t.angle);
        double reach = Math.hypot(t.w, t.h) / 2 + 30, lh = Text.HEIGHT * k, top = -lines.size() * lh / 2;
        double o = 6;
        double[][] around = {{-o, 0}, {o, 0}, {0, -o}, {0, o}, {-4, -4}, {4, -4}, {-4, 4}, {4, 4}};
        area(out, w, h, s, t.x - reach, t.y - reach, t.x + reach, t.y + reach, (x, y, under) -> {
            double px = (x - t.x) * cos + (y - t.y) * sin, py = -(x - t.x) * sin + (y - t.y) * cos;
            int result = under;
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i);
                double lx = px / k + Text.width(l) / 2.0, ly = (py - top - i * lh) / k;
                if (ly < -o / k || ly > Text.HEIGHT + o / k || lx < -o / k - 2 || lx > Text.width(l) + o / k + 2) continue;
                if (outline) {
                    double edge = 0;
                    for (double[] d : around) edge = Math.max(edge, Text.alpha(l, lx + d[0] / k, ly + d[1] / k));
                    result = Renderer.mix(result, 0xFF000000, edge);
                }
                result = Renderer.mix(result, color, Text.alpha(l, lx, ly));
            }
            return result;
        });
    }

    /** grow — насколько расширить форму: так получается чёрная обводка. */
    private static boolean inside(Item t, double x, double y, double grow) {
        double rx = t.w / 2, ry = t.h / 2;
        switch (t.type) {
            case Item.BOX:
                return Math.abs(x) <= rx + grow && Math.abs(y) <= ry + grow;
            case Item.SHOUT, Item.BURST: {
                double a = Math.atan2(y / ry, x / rx) * 14 / (2 * Math.PI);
                double spike = Math.abs(a - Math.floor(a) - 0.5) * 2;
                double r = 0.82 + 0.3 * spike * spike;
                if (Math.hypot(x / (rx * r + grow), y / (ry * r + grow)) <= 1) return true;
                break;
            }
            case Item.THOUGHT: {
                if (Math.hypot(x / (rx * 0.86 + grow), y / (ry * 0.86 + grow)) <= 1) return true;
                double bump = Math.min(rx, ry) * 0.27;
                for (int i = 0; i < 12; i++) {
                    double a = i * Math.PI / 6;
                    if (Math.hypot(x - Math.cos(a) * (rx - bump), y - Math.sin(a) * (ry - bump)) <= bump + grow) return true;
                }
                for (int i = 0; i < 3; i++) {
                    double f = 0.45 + i * 0.27;
                    if (Math.hypot(x - t.tailX * (f + 0.2), y - t.tailY * (f + 0.2)) <= bump * (0.6 - i * 0.16) + grow) return true;
                }
                return false;
            }
            default:
                if (Math.hypot(x / (rx + grow), y / (ry + grow)) <= 1) return true;
        }
        if (!t.hasTail()) return false;
        double len = Math.hypot(t.tailX, t.tailY);
        if (len < 1) return false;
        double along = (x * t.tailX + y * t.tailY) / len, across = Math.abs(x * t.tailY - y * t.tailX) / len;
        return along >= 0 && along <= len + grow * 2 && across <= Math.min(rx, ry) * 0.35 * (1 - along / len) + grow;
    }
}

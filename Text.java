package dev.comics.core;

import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Встроенный шрифт (DejaVu Sans Bold) с кириллицей: одинаков на экране и в экспорте. */
final class Text {
    static final int HEIGHT = 68;
    private record Glyph(int w, byte[] a) { }
    private static final Map<Character, Glyph> GLYPHS = load();

    private static Map<Character, Glyph> load() {
        Map<Character, Glyph> map = new HashMap<>();
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(Text.class.getResourceAsStream("/comics_font.bin")))) {
            for (int n = in.readInt(); n > 0; n--) {
                char c = in.readChar();
                int w = in.readUnsignedByte();
                map.put(c, new Glyph(w, in.readNBytes((w + 4) * HEIGHT)));
            }
        } catch (IOException e) { throw new UncheckedIOException(e); }
        return map;
    }

    private static Glyph glyph(char c) { return GLYPHS.getOrDefault(c, GLYPHS.get('?')); }

    static int width(String s) {
        int w = 0;
        for (char c : s.toCharArray()) w += glyph(c).w;
        return w;
    }

    /** Прозрачность 0..1 в точке строки (в пикселях шрифта). */
    static double alpha(String s, double x, double y) {
        if (y < 0 || y >= HEIGHT) return 0;
        int left = 0;
        double a = 0;
        for (char c : s.toCharArray()) {
            Glyph g = glyph(c);
            double u = x - left + 2;
            if (u >= 0 && u < g.w + 4) a = Math.max(a, (g.a[(int) y * (g.w + 4) + (int) u] & 255) / 255.0);
            left += g.w;
        }
        return a;
    }

    static List<String> wrap(String s, int max) {
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : s.strip().split("\\s+")) {
            String next = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && width(next) > max) {
                lines.add(line);
                line = word;
            } else line = next;
        }
        lines.add(line);
        return lines;
    }
}

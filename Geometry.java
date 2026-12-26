package dev.comics.core;

import dev.comics.core.Model.Panel;
import java.util.*;

public final class Geometry {
    /** {minX, minY, maxX, maxY} */
    public static double[] bounds(List<double[]> p) {
        double[] b = {1e9, 1e9, -1e9, -1e9};
        for (double[] v : p) {
            b[0] = Math.min(b[0], v[0]); b[1] = Math.min(b[1], v[1]);
            b[2] = Math.max(b[2], v[0]); b[3] = Math.max(b[3], v[1]);
        }
        return b;
    }

    public static boolean contains(List<double[]> p, double x, double y) {
        boolean in = false;
        for (int i = 0, j = p.size() - 1; i < p.size(); j = i++) {
            double[] a = p.get(i), b = p.get(j);
            if ((a[1] > y) != (b[1] > y) && x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) in = !in;
        }
        return in;
    }

    public static double area(List<double[]> p) {
        double s = 0;
        for (int i = 0; i < p.size(); i++) {
            double[] a = p.get(i), b = p.get((i + 1) % p.size());
            s += a[0] * b[1] - b[0] * a[1];
        }
        return Math.abs(s) / 2;
    }

    private static double side(double[] a, double[] b, double[] c) {
        return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
    }

    /** Нет самопересечений (вогнутые формы разрешены). */
    public static boolean simple(List<double[]> p) {
        int n = p.size();
        for (int i = 0; i < n; i++)
            for (int j = i + 2; j < n; j++) {
                if (i == 0 && j == n - 1) continue;
                double[] a = p.get(i), b = p.get(i + 1), c = p.get(j), d = p.get((j + 1) % n);
                if (side(a, b, c) * side(a, b, d) < 0 && side(c, d, a) * side(c, d, b) < 0) return false;
            }
        return true;
    }

    /** Все куски многоугольника, где nx*x + ny*y <= c. Работает и с вогнутыми. */
    static List<List<double[]>> split(List<double[]> p, double nx, double ny, double c) {
        c += 1.3e-4; // чтобы вершины не лежали точно на линии
        List<double[]> ring = new ArrayList<>(), crossings = new ArrayList<>();
        Set<double[]> entries = new HashSet<>(), exits = new HashSet<>();
        for (int i = 0; i < p.size(); i++) {
            double[] a = p.get(i), b = p.get((i + 1) % p.size());
            double da = nx * a[0] + ny * a[1] - c, db = nx * b[0] + ny * b[1] - c;
            if (da <= 0) ring.add(a.clone());
            if ((da <= 0) != (db <= 0)) {
                double t = da / (da - db);
                double[] q = {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t};
                ring.add(q);
                crossings.add(q);
                (da <= 0 ? exits : entries).add(q);
            }
        }
        if (crossings.isEmpty()) return ring.isEmpty() ? List.of() : List.of(ring);
        crossings.sort(Comparator.comparingDouble(q -> nx * q[1] - ny * q[0]));
        Map<double[], double[]> partner = new HashMap<>();
        for (int i = 0; i + 1 < crossings.size(); i += 2) {
            partner.put(crossings.get(i), crossings.get(i + 1));
            partner.put(crossings.get(i + 1), crossings.get(i));
        }
        List<List<double[]>> out = new ArrayList<>();
        Set<double[]> used = new HashSet<>();
        for (double[] start : ring) {
            if (!entries.contains(start) || used.contains(start)) continue;
            List<double[]> piece = new ArrayList<>();
            double[] q = start;
            while (q != null && used.add(q)) {
                int i = ring.indexOf(q);
                piece.add(q);
                while (!exits.contains(q)) {
                    q = ring.get(++i % ring.size());
                    piece.add(q);
                }
                q = partner.get(q);
            }
            out.add(piece);
        }
        return out;
    }

    /** Разрез по прямой через две точки, от края до края панели. null, если прямая не задевает панель. */
    public static List<Panel> cut(Panel src, double x0, double y0, double x1, double y1, double gutter) {
        double len = Math.hypot(x1 - x0, y1 - y0);
        if (len < 1) return null;
        double nx = -(y1 - y0) / len, ny = (x1 - x0) / len, c = nx * x0 + ny * y0;
        List<Panel> first = pieces(src, split(src.pts, nx, ny, c - gutter / 2));
        List<Panel> second = pieces(src, split(src.pts, -nx, -ny, -c - gutter / 2));
        if (first.isEmpty() || second.isEmpty()) return null;
        first.addAll(second);
        return first;
    }

    private static List<Panel> pieces(Panel src, List<List<double[]>> polys) {
        List<Panel> out = new ArrayList<>();
        for (List<double[]> pts : polys) {
            if (pts.size() < 3 || area(pts) < 4000) continue;
            Panel p = new Panel();
            p.pts.addAll(pts);
            p.bg = src.bg; p.image = src.image; p.ix = src.ix; p.iy = src.iy; p.scale = src.scale;
            out.add(p);
        }
        return out;
    }

    public static void scale(Panel p, double k) {
        double[] b = bounds(p.pts);
        double cx = (b[0] + b[2]) / 2, cy = (b[1] + b[3]) / 2;
        for (double[] v : p.pts) {
            v[0] = cx + (v[0] - cx) * k;
            v[1] = cy + (v[1] - cy) * k;
        }
        p.ix = cx + (p.ix - cx) * k;
        p.iy = cy + (p.iy - cy) * k;
        p.scale *= k;
    }
}

import dev.comics.core.*;
import dev.comics.core.Model.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Files;

public class CoreTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("OK " + what);
    }

    public static void main(String[] args) throws Exception {
        Panel p = Templates.rect(0, 0, 1000, 1000);
        for (int deg = 0; deg < 180; deg += 7) {
            double a = Math.toRadians(deg);
            var parts = Geometry.cut(p, 500, 500, 500 + 100 * Math.cos(a), 500 + 100 * Math.sin(a), 42);
            if (parts == null || parts.size() != 2 || !parts.stream().allMatch(q -> Geometry.simple(q.pts)))
                throw new AssertionError("angle " + deg);
        }
        check(true, "cut at any angle");
        check(Geometry.cut(p, 0, 5000, 100, 5000, 42) == null, "miss rejected");
        var u = Templates.create(7).panels.get(4); // U-образная панель
        var parts = Geometry.cut(u, 0, 2500, 2000, 2500, 42);
        check(parts != null && parts.size() == 3 && parts.stream().allMatch(q -> Geometry.simple(q.pts)), "concave cut");

        BufferedImage sheet = new BufferedImage(7 * 210, 2 * 320, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < Templates.COUNT; i++) {
            Page page = Templates.create(i);
            check(page.panels.stream().allMatch(q -> Geometry.simple(q.pts)), "template " + i);
            sheet.setRGB(i % 7 * 210, i / 7 * 320, 200, 310, Renderer.render(page, 200, 310, n -> null, -1), 0, 200);
        }
        javax.imageio.ImageIO.write(sheet, "png", new File("/home/claude/templates.png"));

        Page page = Templates.create(1);
        int[][] spec = {{0, 500, 500}, {1, 1450, 500}, {2, 600, 1500}, {3, 1400, 1500}, {4, 500, 2500}, {5, 1450, 2500}};
        for (int[] s : spec) {
            Item t = new Item();
            t.type = s[0]; t.x = s[1]; t.y = s[2]; t.w = 750; t.h = 450; t.tailX = -100; t.tailY = 380;
            t.text = t.isSfx() ? "БАМ!" : "Привет, это длинная реплика героя комикса!";
            t.color = t.isSfx() ? 0xFFF8E45C : 0xFFFFFFFF;
            t.angle = t.isSfx() ? -0.15 : 0;
            page.items.add(t);
        }
        BufferedImage out = new BufferedImage(600, 928, BufferedImage.TYPE_INT_RGB);
        out.setRGB(0, 0, 600, 928, Renderer.render(page, 600, 928, n -> null, -1), 0, 600);
        javax.imageio.ImageIO.write(out, "png", new File("/home/claude/preview.png"));

        var dir = Files.createTempDirectory("comics");
        try (var v1 = new DataOutputStream(new FileOutputStream(dir.resolve("old.comic").toFile()))) {
            v1.writeInt(1); v1.writeUTF("Старый"); v1.writeLong(1); v1.writeLong(1); v1.writeInt(1); v1.writeInt(0);
        }
        Store st = new Store(dir);
        check(st.projects.size() == 1 && st.broken.isEmpty(), "stage 1 project loads");
        Project a = st.create("Новый");
        check(!st.rename(a, "старый") && st.rename(a, "Другой"), "rename keeps names unique");
        a.pages.set(0, page);
        st.save(a);
        check(new Store(dir).projects.stream().anyMatch(x -> x.pages.get(0).items.size() == 6), "items saved");
        st.delete(a);
        check(new Store(dir).projects.size() == 1, "delete");
        int[] px = new int[96 * 48];
        Pixels.window(px, 96, 48);
        Pixels.fill(px, 96, 48, 48, 24, 0xFF000001);
        check(px[24 * 96 + 48] == 0xFF000001 && px[0] == 0, "pixel tools");
    }
}

package com.android.wallpaper;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;

public final class WallpaperStoreTest {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private interface Action { void run() throws Exception; }
    private static void rejects(Action action, String message) throws Exception {
        try { action.run(); } catch (IOException expected) { return; }
        throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("wallpaper-store-test-");
        try {
            Path config = dir.resolve("wallpaper.properties"); WallpaperStore store = new WallpaperStore(config);
            check(store.load().builtin.equals("mountain"), "Missing config defaults to mountain");
            store.save(WallpaperStore.builtin("dusk"));
            check(new WallpaperStore(config).load().builtin.equals("dusk"), "Builtin survives restart");
            String revision = store.revision(); store.save(WallpaperStore.builtin("ocean"));
            check(!revision.equals(store.revision()), "Atomic replacements invalidate desktop cache");
            BufferedImage source = new BufferedImage(300, 100, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = source.createGraphics();
            g.setColor(Color.RED); g.fillRect(0,0,100,100); g.setColor(Color.GREEN); g.fillRect(100,0,100,100); g.setColor(Color.BLUE); g.fillRect(200,0,100,100); g.dispose();
            BufferedImage square = WallpaperStore.crop(source, 100, 100);
            check(square.getRGB(0,50) == Color.GREEN.getRGB() && square.getRGB(99,50) == Color.GREEN.getRGB(), "Wide image center-crops without stretching");
            Path original = dir.resolve("source.jpg"); ImageIO.write(source, "jpeg", original.toFile());
            WallpaperStore.Selection selection = store.importImage(original);
            check(selection.isImage() && store.load().file.equals(selection.file), "Import writes config after managed copy");
            Files.delete(original);
            BufferedImage restored = new WallpaperStore(config).render(store.load(), 640, 800);
            check(restored.getWidth() == 640 && restored.getHeight() == 800, "Managed image survives source removal and restart/resize");
            byte[] saved = Files.readAllBytes(config);
            Path bad = dir.resolve("bad.png"); Files.write(bad, new byte[]{1,2,3});
            rejects(() -> store.importImage(bad), "Corrupt import rejected");
            check(Arrays.equals(saved, Files.readAllBytes(config)), "Failed import preserves prior configuration");
            revision = store.revision(); Files.delete(dir.resolve("wallpapers").resolve(selection.file));
            check(!revision.equals(store.revision()), "Missing managed file invalidates cache");
            rejects(() -> store.render(store.load(), 100, 100), "Missing image reported for caller fallback");
            BufferedImage large = new BufferedImage(5000, 2000, BufferedImage.TYPE_INT_RGB);
            Path big = dir.resolve("large.png"); ImageIO.write(large, "png", big.toFile());
            BufferedImage bounded = WallpaperStore.readImage(big);
            check(bounded.getWidth() <= 4096 && (long) bounded.getWidth() * bounded.getHeight() <= 8L*1024*1024, "Large images subsampled before decoding");
            for (String invalid : new String[]{"version=99\n", "version=1\nscale=centerCrop\ntype=image\nfile=../source.jpg\n", "version=1\nscale=centerCrop\ntype=builtin\nbuiltin=unknown\n"}) {
                Files.write(config, invalid.getBytes("UTF-8")); rejects(() -> store.load(), "Invalid config rejected");
                check(invalid.equals(new String(Files.readAllBytes(config), "UTF-8")), "Invalid config not overwritten while reading");
            }
            Path blocked = dir.resolve("blocked"); Files.write(blocked, new byte[]{1});
            rejects(() -> new WallpaperStore(blocked.resolve("wallpaper.properties")).save(WallpaperStore.builtin("mountain")), "Save failure reported");
            try (java.util.stream.Stream<Path> paths = Files.walk(dir)) {
                check(paths.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")), "Atomic temporary files cleaned up");
            }
            System.out.println("PASS: wallpaper persistence, independent import, center crop, bounded large-image decode, invalid files/config, cache invalidation and atomic save failure");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(dir)) {
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
            }
        }
    }
}

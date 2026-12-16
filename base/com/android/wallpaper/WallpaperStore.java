package com.android.wallpaper;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import javax.imageio.*;
import javax.imageio.stream.ImageInputStream;

/** Shared, versioned wallpaper profile. All methods that touch files run on a worker. */
public final class WallpaperStore {
    private static final long MAX_FILE = 64L * 1024 * 1024;
    private static final long MAX_DECODE_PIXELS = 8L * 1024 * 1024;
    private final Path config, directory;
    public static final class Selection {
        public final String builtin, file;
        private Selection(String builtin, String file) { this.builtin = builtin; this.file = file; }
        public boolean isImage() { return file != null; }
    }
    public WallpaperStore(Path config) {
        this.config = config.toAbsolutePath().normalize(); directory = this.config.getParent().resolve("wallpapers");
    }
    public static WallpaperStore userStore() {
        return new WallpaperStore(Paths.get(System.getProperty("framework.wallpaper.file",
                Paths.get(System.getProperty("user.home"), ".framework", "wallpaper.properties").toString())));
    }
    public static Selection builtin(String id) {
        if (!Arrays.asList("mountain", "dusk", "ocean", "ripples", "stars", "fireflies", "particles").contains(id)) throw new IllegalArgumentException("未知内置壁纸");
        return new Selection(id, null);
    }
    public Selection load() throws IOException {
        if (Files.notExists(config)) return builtin("mountain");
        if (Files.size(config) > 16384) throw new IOException("壁纸配置文件过大");
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(config)) { props.load(in); }
        catch (IllegalArgumentException error) { throw new IOException("壁纸配置格式错误", error); }
        if (!"1".equals(props.getProperty("version")) || !"centerCrop".equals(props.getProperty("scale")))
            throw new IOException("不支持的壁纸配置版本或显示方式");
        if ("builtin".equals(props.getProperty("type"))) {
            try { return builtin(props.getProperty("builtin")); }
            catch (IllegalArgumentException error) { throw new IOException("未知内置壁纸", error); }
        }
        String file = props.getProperty("file", "");
        if (!"image".equals(props.getProperty("type")) || !file.matches("wallpaper-[a-f0-9-]+\\.png"))
            throw new IOException("无效的壁纸文件名");
        return new Selection(null, file);
    }
    /** Includes image metadata so deletion/replacement also invalidates the desktop cache. */
    public String revision() throws IOException {
        if (Files.notExists(config)) return "default";
        if (Files.size(config) > 16384) return "oversized:" + Files.getLastModifiedTime(config);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(Files.readAllBytes(config));
            try {
                Selection value = load();
                if (value.isImage()) {
                    Path image = directory.resolve(value.file);
                    digest.update((Files.size(image) + ":" + Files.getLastModifiedTime(image)).getBytes("UTF-8"));
                }
            } catch (IOException error) { digest.update((byte) 0); }
            return Base64.getEncoder().encodeToString(digest.digest());
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    public BufferedImage render(Selection value, int width, int height) throws IOException {
        if (width < 1 || height < 1 || (long) width * height > 16777216L) throw new IllegalArgumentException("壁纸输出尺寸过大");
        return value.isImage() ? crop(readImage(directory.resolve(value.file)), width, height)
                : WallpaperRenderer.builtin(value.builtin, width, height);
    }
    /** Read image headers first; subsample huge images before allocation, with a bounded decoded size. */
    public static BufferedImage readImage(Path path) throws IOException {
        if (!Files.isRegularFile(path)) throw new IOException("图片不存在或不是普通文件");
        if (Files.size(path) > MAX_FILE) throw new IOException("请选择不超过 64 MB 的 PNG 或 JPEG 图片");
        try (ImageInputStream input = ImageIO.createImageInputStream(path.toFile())) {
            if (input == null) throw new IOException("无法读取图片");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("图片已损坏或格式不受支持");
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!format.equalsIgnoreCase("png") && !format.equalsIgnoreCase("jpeg")) throw new IOException("仅支持 PNG 和 JPEG 图片");
                reader.setInput(input, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || w > 100000 || h > 100000) throw new IOException("图片尺寸无效或过大");
                int sample = 1;
                while (((w + sample - 1L) / sample) * ((h + sample - 1L) / sample) > MAX_DECODE_PIXELS
                        || (w + sample - 1L) / sample > 4096 || (h + sample - 1L) / sample > 4096) sample++;
                ImageReadParam params = reader.getDefaultReadParam(); params.setSourceSubsampling(sample, sample, 0, 0);
                BufferedImage image = reader.read(0, params);
                if (image == null) throw new IOException("图片无法解码");
                return image;
            } finally { reader.dispose(); }
        } catch (RuntimeException error) { throw new IOException("图片已损坏，无法解码", error); }
    }
    public static BufferedImage crop(BufferedImage source, int width, int height) {
        if (width < 1 || height < 1 || (long) width * height > 16777216L) throw new IllegalArgumentException("壁纸输出尺寸过大");
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = result.createGraphics();
        try {
            g.setColor(new Color(0xb6d6c7)); g.fillRect(0, 0, width, height);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            double scale = Math.max((double) width / source.getWidth(), (double) height / source.getHeight());
            int w = (int) Math.ceil(source.getWidth() * scale), h = (int) Math.ceil(source.getHeight() * scale);
            g.drawImage(source, (width - w) / 2, (height - h) / 2, w, h, null);
        } finally { g.dispose(); }
        return result;
    }
    /** Import a normalized, bounded PNG; the original file is no longer needed after applying. */
    public Selection importImage(Path source) throws IOException {
        BufferedImage image = readImage(source);
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "import-", ".tmp");
        String name = "wallpaper-" + UUID.randomUUID() + ".png";
        Path target = directory.resolve(name);
        try {
            try (FileOutputStream output = new FileOutputStream(temporary.toFile())) {
                if (!ImageIO.write(image, "png", output)) throw new IOException("无法保存壁纸图片");
                output.getFD().sync();
            }
            replace(temporary, target);
            Selection value = new Selection(null, name);
            try { save(value); } catch (IOException error) { Files.deleteIfExists(target); throw error; }
            return value;
        } finally { Files.deleteIfExists(temporary); }
    }
    public void save(Selection value) throws IOException {
        Properties props = new Properties(); props.setProperty("version", "1"); props.setProperty("scale", "centerCrop");
        props.setProperty("type", value.isImage() ? "image" : "builtin");
        props.setProperty(value.isImage() ? "file" : "builtin", value.isImage() ? value.file : value.builtin);
        Files.createDirectories(config.getParent());
        Path temporary = Files.createTempFile(config.getParent(), "wallpaper-config-", ".tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(temporary.toFile())) {
                props.store(output, "Framework desktop wallpaper"); output.getFD().sync();
            }
            replace(temporary, config);
        } finally { Files.deleteIfExists(temporary); }
    }
    private static void replace(Path from, Path to) throws IOException {
        try { Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException error) { Files.move(from, to, StandardCopyOption.REPLACE_EXISTING); }
    }
}

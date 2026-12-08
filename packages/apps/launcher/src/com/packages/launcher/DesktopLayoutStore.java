package com.packages.launcher;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Versioned local layout, flushed to a sibling temporary file before atomic replacement. */
final class DesktopLayoutStore {
    private static final int MAX_APPS = 10000;
    private final Path file;
    DesktopLayoutStore(Path file) { this.file = file.toAbsolutePath().normalize(); }
    static DesktopLayoutStore userStore() {
        return new DesktopLayoutStore(Paths.get(System.getProperty("framework.launcher.layout",
                Paths.get(System.getProperty("user.home"), ".framework", "launcher-layout.properties").toString())));
    }
    DesktopLayout load() throws IOException {
        if (Files.notExists(file)) return new DesktopLayout();
        if (Files.size(file) > 1024 * 1024) throw new IOException("桌面布局文件过大");
        Properties values = new Properties();
        try (InputStream input = Files.newInputStream(file)) { values.load(input); }
        catch (IllegalArgumentException error) { throw new IOException("桌面布局格式错误", error); }
        if (!"1".equals(values.getProperty("version"))) throw new IOException("不支持的桌面布局版本");
        return new DesktopLayout(read(values, "app", MAX_APPS), read(values, "dock", MAX_APPS), true);
    }
    private static List<String> read(Properties values, String prefix, int maximum) throws IOException {
        try {
            int count = Integer.parseInt(values.getProperty(prefix + ".count", ""));
            if (count < 0 || count > maximum) throw new IllegalArgumentException("Invalid count");
            List<String> result = new ArrayList<>(); Set<String> seen = new HashSet<>();
            for (int i = 0; i < count; i++) {
                String id = values.getProperty(prefix + "." + i);
                if (id == null || id.trim().isEmpty() || id.length() > 2048 || !seen.add(id))
                    throw new IllegalArgumentException("Invalid component");
                result.add(id);
            }
            return result;
        } catch (IllegalArgumentException error) { throw new IOException("无效的桌面布局：" + prefix, error); }
    }
    void save(DesktopLayout layout) throws IOException {
        Properties values = new Properties(); values.setProperty("version", "1");
        write(values, "app", layout.order()); write(values, "dock", layout.dock());
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "launcher-layout-", ".tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(temporary.toFile())) {
                values.store(output, "Framework Launcher layout"); output.getFD().sync();
            }
            try { Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException error) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }
    }
    private static void write(Properties values, String prefix, List<String> ids) {
        values.setProperty(prefix + ".count", Integer.toString(ids.size()));
        for (int i = 0; i < ids.size(); i++) values.setProperty(prefix + "." + i, ids.get(i));
    }
}

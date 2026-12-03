package com.android.pm;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

/** Persistent disabled flags and recoverable user-package removal; one SystemServer per root. */
final class PackageState {
    private final Path file, apps;
    private Properties state = new Properties();

    PackageState(File root) throws IOException {
        file = root.toPath().resolve("data/system/packages.properties");
        apps = root.toPath().resolve("data/app").toFile().getCanonicalFile().toPath();
        if (Files.exists(file)) try (InputStream in = Files.newInputStream(file)) { state.load(in); }
        recover();
    }

    boolean disabled(String name) { return Boolean.parseBoolean(state.getProperty("disabled." + name)); }

    void enabled(String name, boolean enabled) throws IOException {
        Properties next = copy();
        if (enabled) next.remove("disabled." + name); else next.setProperty("disabled." + name, "true");
        save(next);
    }

    Path userPath(File codePath) throws IOException {
        Path path = codePath.getCanonicalFile().toPath();
        if (!apps.equals(path.getParent()) || path.getFileName().toString().startsWith(".")
                || !Files.exists(path, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Only direct user installations under data/app can be deleted");
        return path;
    }

    void remove(String name, Path path) throws IOException {
        String token = ".removed-" + UUID.randomUUID();
        Path trash = apps.resolve(token);
        boolean wasDisabled = disabled(name);
        Properties next = copy();
        next.setProperty("disabled." + name, "true");
        next.setProperty("trash." + token, name);
        next.setProperty("source." + token, path.getFileName().toString());
        next.setProperty("prior." + token, Boolean.toString(wasDisabled));
        save(next);
        try {
            // Same-directory atomic rename: never fall back to a partial recursive copy.
            Files.move(path, trash, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            try { finish(token, name, wasDisabled); } catch (IOException rollback) { e.addSuppressed(rollback); }
            throw e;
        }
        try { deleteTree(trash); finish(token, name, false); }
        catch (IOException e) {
            // Hidden installation is no longer runnable; boot retries the durable cleanup record.
            com.android.util.Log.w("Package cleanup deferred: " + e.getMessage());
        }
    }

    private void recover() throws IOException {
        for (String key : new ArrayList<>(state.stringPropertyNames())) {
            if (!key.startsWith("trash.")) continue;
            String token = key.substring(6), name = state.getProperty(key);
            String source = state.getProperty("source." + token, "");
            if (!token.matches("\\.removed-[0-9a-fA-F-]{36}") || source.isEmpty()
                    || source.startsWith(".") || source.contains("/") || source.contains("\\"))
                throw new IOException("Invalid package cleanup record");
            Path trash = apps.resolve(token);
            boolean originalExists = Files.exists(apps.resolve(source), LinkOption.NOFOLLOW_LINKS);
            boolean trashExists = Files.exists(trash, LinkOption.NOFOLLOW_LINKS);
            // A new installation at the old location must never be touched by recovery.
            try {
                if (trashExists) deleteTree(trash);
                finish(token, name, !trashExists && originalExists
                        && Boolean.parseBoolean(state.getProperty("prior." + token)));
            } catch (IOException e) { com.android.util.Log.w("Package cleanup pending: " + e.getMessage()); }
        }
    }

    private void finish(String token, String name, boolean disabled) throws IOException {
        Properties next = copy();
        next.remove("trash." + token); next.remove("source." + token); next.remove("prior." + token);
        if (disabled) next.setProperty("disabled." + name, "true"); else next.remove("disabled." + name);
        save(next);
    }

    private Properties copy() { Properties next = new Properties(); next.putAll(state); return next; }

    private void save(Properties next) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "packages-", ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(temp.toFile())) {
                next.store(out, "Desktop application state"); out.getFD().sync();
            }
            // Keep the previous state if atomic replacement is unsupported or fails.
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            state = next;
        } finally { Files.deleteIfExists(temp); }
    }

    static void deleteTree(Path path) throws IOException {
        Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file); return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path directory, IOException error) throws IOException {
                if (error != null) throw error;
                Files.delete(directory); return FileVisitResult.CONTINUE;
            }
        });
    }
}

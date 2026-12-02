package com.android.net;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.*;

/** Shared wire format and local MQChat bridge used by planet visitors. */
public final class PlanetLink {
    public static final String VERSION = "windward-planet-1";
    private static final int MAX_MESSAGE = 65536, MAX_FIELDS = 64;

    private PlanetLink() {}

    public static Path directory() {
        return Paths.get(System.getProperty("framework.mqchat.dataDir",
                Paths.get(System.getProperty("user.home"), ".mqchat").toString()));
    }

    public static String planet(String owner) {
        return UUID.nameUUIDFromBytes(("windward:" + UUID.fromString(owner))
                .getBytes(StandardCharsets.UTF_8)).toString();
    }

    public static long seed(String owner) {
        return UUID.fromString(planet(owner)).getMostSignificantBits() & Long.MAX_VALUE;
    }

    public static String secret() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String pack(String... fields) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            write(new DataOutputStream(bytes), fields);
            return Base64.getEncoder().encodeToString(bytes.toByteArray());
        } catch (IOException e) {
            throw new IllegalArgumentException(e);
        }
    }

    public static String[] unpack(String encoded) throws IOException {
        try {
            if (encoded.length() > 90000) throw new IOException("消息过大");
            return read(new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(encoded))));
        } catch (IllegalArgumentException e) {
            throw new IOException("无效消息", e);
        }
    }

    /** A length-prefixed payload containing a field count and UTF-8 byte strings. */
    public static void write(DataOutputStream output, String... fields) throws IOException {
        if (fields.length > MAX_FIELDS) throw new IOException("字段过多");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream payload = new DataOutputStream(bytes);
        payload.writeInt(fields.length);
        for (String field : fields) {
            byte[] text = field.getBytes(StandardCharsets.UTF_8);
            payload.writeInt(text.length);
            payload.write(text);
        }
        byte[] message = bytes.toByteArray();
        if (message.length > MAX_MESSAGE) throw new IOException("消息过大");
        output.writeInt(message.length);
        output.write(message);
        output.flush();
    }

    public static String[] read(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 4 || length > MAX_MESSAGE) throw new IOException("无效消息长度");
        byte[] message = new byte[length];
        input.readFully(message);
        DataInputStream payload = new DataInputStream(new ByteArrayInputStream(message));
        int count = payload.readInt();
        if (count < 0 || count > MAX_FIELDS) throw new IOException("无效字段数量");
        String[] fields = new String[count];
        for (int i = 0; i < count; i++) {
            int size = payload.readInt();
            if (size < 0 || size > payload.available()) throw new IOException("无效字段长度");
            byte[] text = new byte[size];
            payload.readFully(text);
            fields[i] = new String(text, StandardCharsets.UTF_8);
        }
        if (payload.available() != 0) throw new IOException("消息存在多余数据");
        return fields;
    }

    /** Authenticates to the loopback bridge; strips OK or reports its error. */
    public static String[] call(Path directory, String... command) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(directory.resolve("planet-bridge.properties"))) {
            properties.load(input);
        }
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(),
                    Integer.parseInt(properties.getProperty("port"))), 800);
            socket.setSoTimeout(2000);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF(properties.getProperty("secret"));
            write(output, command);
            String[] reply = read(new DataInputStream(socket.getInputStream()));
            if (reply.length == 0 || !"OK".equals(reply[0])) {
                throw new IOException(reply.length > 1 ? reply[1] : "MQCHAT 星球服务不可用");
            }
            return Arrays.copyOfRange(reply, 1, reply.length);
        } catch (NumberFormatException | NullPointerException e) {
            throw new IOException("MQCHAT 连接信息无效", e);
        }
    }

    public static void privateFile(Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } catch (IOException | UnsupportedOperationException ignored) {}
    }

    public static void atomicProperties(Path file, Properties properties) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "planet-", ".tmp");
        try {
            privateFile(temp);
            try (OutputStream output = Files.newOutputStream(temp)) {
                properties.store(output, "Planet local state");
            }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            privateFile(file);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}

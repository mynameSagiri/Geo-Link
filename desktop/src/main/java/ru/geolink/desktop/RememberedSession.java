package ru.geolink.desktop;

import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.WinCrypt;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

/** One Windows-user-protected session per server. Passwords are never stored. */
final class RememberedSession {
    private final Path file;
    private final byte[] endpoint;

    RememberedSession(String base) {
        endpoint = base.getBytes(StandardCharsets.UTF_8);
        try {
            String key = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(endpoint));
            file = Path.of(System.getProperty("user.home"), ".geolink", "sessions", key + ".bin");
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    String read() throws IOException {
        byte[] sealed;
        try { sealed = Files.readAllBytes(file); }
        catch (NoSuchFileException absent) { return ""; }
        try {
            byte[] plain = Crypt32Util.cryptUnprotectData(sealed, endpoint, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null);
            try {
                String token = new String(plain, StandardCharsets.US_ASCII);
                if (!token.matches("[0-9a-f]{64}")) throw new IOException("Сохранённый вход повреждён.");
                return token;
            } finally { Arrays.fill(plain, (byte)0); }
        } catch (RuntimeException | LinkageError error) {
            throw new IOException("Windows не удалось открыть сохранённый вход.", error);
        }
    }

    void save(String token) throws IOException {
        byte[] plain = token.getBytes(StandardCharsets.US_ASCII);
        byte[] sealed;
        try {
            sealed = Crypt32Util.cryptProtectData(plain, endpoint, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "GeoLink", null);
        } catch (RuntimeException | LinkageError error) {
            throw new IOException("Windows не удалось сохранить вход.", error);
        } finally { Arrays.fill(plain, (byte)0); }
        Files.createDirectories(file.getParent());
        synchronized (RememberedSession.class) {
            try (var channel = lockChannel(); var lock = channel.lock()) {
                Path temp = Files.createTempFile(file.getParent(), "login-", ".tmp");
                try {
                    Files.write(temp, sealed);
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } finally { Files.deleteIfExists(temp); }
            }
        }
    }

    // During expiry or logout, an older window must not clear a newer login.
    void forget(String expected) throws IOException {
        if (Files.notExists(file)) return;
        synchronized (RememberedSession.class) {
            try (var channel = lockChannel(); var lock = channel.lock()) {
                if (expected == null || expected.equals(read())) Files.deleteIfExists(file);
            }
        }
    }

    private FileChannel lockChannel() throws IOException {
        return FileChannel.open(file.resolveSibling(file.getFileName() + ".lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
    }
}

package com.example.aitaskwidget;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.regex.Pattern;

/** Small, platform-independent checks used by the APK updater and its tests. */
final class UpdateProtocol {
    static final String REPO = "leehs-coder/ai-crew-board";
    static final String RELEASE_URL = "https://api.github.com/repos/" + REPO + "/releases/latest";
    static final String APK = "ai-crew-board.apk";
    static final String MANIFEST = "ai-crew-board-update.json";
    static final long APK_LIMIT = 100L * 1024 * 1024;
    static final long METADATA_LIMIT = 128 * 1024;
    private static final Pattern TAG = Pattern.compile("v[0-9]+\\.[0-9]+\\.[0-9]+");
    private static final Pattern HASH = Pattern.compile("[a-fA-F0-9]{64}");

    static boolean validTag(String tag) { return tag != null && TAG.matcher(tag).matches(); }
    static boolean validHash(String hash) { return hash != null && HASH.matcher(hash).matches(); }
    static boolean newer(long installed, long remote) { return remote > installed && remote <= Integer.MAX_VALUE; }

    static boolean canonicalAsset(String url, String tag, String name) {
        return validTag(tag) && (APK.equals(name) || MANIFEST.equals(name)) &&
                ("https://github.com/" + REPO + "/releases/download/" + tag + "/" + name).equals(url);
    }

    static boolean allowedRedirect(String value) {
        if (value == null) return false;
        try {
            URI uri = URI.create(value);
            if (!"https".equals(uri.getScheme()) || uri.getUserInfo() != null ||
                    (uri.getPort() != -1 && uri.getPort() != 443) || uri.getFragment() != null) return false;
            String host = uri.getHost();
            return "release-assets.githubusercontent.com".equals(host) ||
                    "objects.githubusercontent.com".equals(host) ||
                    "github-releases.githubusercontent.com".equals(host);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static String copyAndHash(InputStream input, OutputStream output, long limit, long expected) throws IOException {
        if (limit <= 0 || expected < -1 || expected > limit) throw new IOException("Invalid size");
        byte[] buffer = new byte[32768];
        long total = 0;
        MessageDigest digest = sha256();
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > limit || (expected >= 0 && total > expected)) throw new IOException("Update too large");
            digest.update(buffer, 0, count);
            output.write(buffer, 0, count);
        }
        if (expected >= 0 && total != expected) throw new IOException("Update size mismatch");
        return hex(digest.digest());
    }

    static boolean equalHash(String expected, String received) {
        if (!validHash(expected) || !validHash(received)) return false;
        return MessageDigest.isEqual(expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII),
                received.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }

    static String hash(byte[] bytes) { return hex(sha256().digest(bytes)); }
    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            int value = b & 255;
            result.append("0123456789abcdef".charAt(value >>> 4))
                  .append("0123456789abcdef".charAt(value & 15));
        }
        return result.toString();
    }
}

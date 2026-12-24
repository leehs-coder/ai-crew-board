package com.example.aitaskwidget;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class UpdateProtocolTest {
    @Test public void onlyCanonicalRepoAndAssets() {
        String path = "https://github.com/leehs-coder/ai-crew-board/releases/download/v0.8.0/";
        assertTrue(UpdateProtocol.canonicalAsset(path + UpdateProtocol.APK, "v0.8.0", UpdateProtocol.APK));
        assertTrue(UpdateProtocol.canonicalAsset(path + UpdateProtocol.MANIFEST, "v0.8.0", UpdateProtocol.MANIFEST));
        assertFalse(UpdateProtocol.canonicalAsset(path.replace("leehs-coder", "evil") + UpdateProtocol.APK, "v0.8.0", UpdateProtocol.APK));
        assertFalse(UpdateProtocol.canonicalAsset(path + UpdateProtocol.APK + "?other=1", "v0.8.0", UpdateProtocol.APK));
        assertFalse(UpdateProtocol.canonicalAsset(path + "other.apk", "v0.8.0", "other.apk"));
        assertFalse(UpdateProtocol.validTag("v0.8.0-rc1"));
        assertFalse(UpdateProtocol.validTag("v0.8.0/../bad"));
    }

    @Test public void rejectsNonGitHubRedirects() {
        assertTrue(UpdateProtocol.allowedRedirect("https://release-assets.githubusercontent.com/path?sig=abcd"));
        assertTrue(UpdateProtocol.allowedRedirect("https://objects.githubusercontent.com/path"));
        assertFalse(UpdateProtocol.allowedRedirect("http://release-assets.githubusercontent.com/path"));
        assertFalse(UpdateProtocol.allowedRedirect("https://release-assets.githubusercontent.com.evil.test/path"));
        assertFalse(UpdateProtocol.allowedRedirect("https://evil@release-assets.githubusercontent.com/path"));
        assertFalse(UpdateProtocol.allowedRedirect("https://release-assets.githubusercontent.com:1234/path"));
        assertFalse(UpdateProtocol.allowedRedirect(null));
    }

    @Test public void onlyMonotonicVersions() {
        assertTrue(UpdateProtocol.newer(8, 9));
        assertFalse(UpdateProtocol.newer(8, 8));
        assertFalse(UpdateProtocol.newer(8, 7));
        assertFalse(UpdateProtocol.newer(8, Integer.MAX_VALUE + 1L));
    }

    @Test public void verifiesExactBytesAndChecksum() throws Exception {
        byte[] bytes = "abc".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        String hash = UpdateProtocol.copyAndHash(new ByteArrayInputStream(bytes), output, 10, 3);
        assertArrayEquals(bytes, output.toByteArray());
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash);
        assertTrue(UpdateProtocol.equalHash(hash.toUpperCase(java.util.Locale.ROOT), hash));
        assertFalse(UpdateProtocol.equalHash("abcd", hash));
        assertFalse(UpdateProtocol.equalHash("aa" + hash.substring(2), hash));
    }

    @Test public void rejectsSizeMismatchAndOversize() throws Exception {
        byte[] bytes = {1, 2, 3};
        try {
            UpdateProtocol.copyAndHash(new ByteArrayInputStream(bytes), new ByteArrayOutputStream(), 2, -1);
            fail("oversize accepted");
        } catch (IOException expected) {}
        try {
            UpdateProtocol.copyAndHash(new ByteArrayInputStream(bytes), new ByteArrayOutputStream(), 10, 4);
            fail("truncation accepted");
        } catch (IOException expected) {}
    }
}

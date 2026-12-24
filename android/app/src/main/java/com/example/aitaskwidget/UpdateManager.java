package com.example.aitaskwidget;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;

/** Automatic release download with explicit Android system installation (never silent install). */
public final class UpdateManager {
    private static final long INTERVAL = 6L * 60 * 60 * 1000;
    private static final long RETRY = 15L * 60 * 1000;
    private static final int JOB = 0x41494342;
    private static final int NOTICE = 121;
    public static final int INSTALL_SETTINGS = 4780;
    static final String ACTION_INSTALL = "com.example.aitaskwidget.OPEN_UPDATE";
    private static final String CHANNEL = "apk_updates";
    static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean foregroundCheck = new AtomicBoolean();
    private static final OutputStream DISCARD = new OutputStream() {
        @Override public void write(int value) {}
        @Override public void write(byte[] bytes, int offset, int length) {}
    };

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("app_updates", Context.MODE_PRIVATE);
    }
    private static File directory(Context c) { return new File(c.getFilesDir(), "updates"); }
    private static File apk(Context c, Pending value) {
        return new File(directory(c), value.code + "-" + value.digest + ".apk");
    }

    public static void schedule(Context c) {
        JobScheduler scheduler = c.getSystemService(JobScheduler.class);
        if (scheduler == null || scheduler.getPendingJob(JOB) != null) return;
        try {
            scheduler.schedule(new JobInfo.Builder(JOB, new ComponentName(c, UpdateJobService.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(INTERVAL, 60L * 60 * 1000)
                    .setPersisted(true).build());
        } catch (RuntimeException ignored) { /* App-open/manual checks still work. */ }
    }

    private static final class Pending {
        final long code, bytes;
        final String name, digest;
        Pending(long code, String name, long bytes, String digest) {
            this.code = code; this.name = name; this.bytes = bytes; this.digest = digest;
        }
    }
    private static final class Result {
        final Pending pending;
        final String message;
        Result(Pending pending, String message) { this.pending = pending; this.message = message; }
    }
    private static final class NoRelease extends IOException {}
    private static final class SignatureMismatch extends IOException {}

    private static int signingFlags() {
        return Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
    }

    @SuppressWarnings("deprecation")
    private static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private static PackageInfo installed(Context c) throws PackageManager.NameNotFoundException {
        return c.getPackageManager().getPackageInfo(c.getPackageName(), signingFlags());
    }

    @SuppressWarnings("deprecation")
    private static Set<String> signers(PackageInfo info) {
        Signature[] signatures = Build.VERSION.SDK_INT >= 28
                ? (info.signingInfo != null ? info.signingInfo.getApkContentsSigners() : null)
                : info.signatures;
        Set<String> result = new HashSet<>();
        if (signatures != null) for (Signature signature : signatures) {
            result.add(UpdateProtocol.hash(signature.toByteArray()));
        }
        return result;
    }

    private static void verify(Context c, File file, Pending expected) throws Exception {
        if (!file.isFile() || file.length() != expected.bytes || expected.bytes <= 0 ||
                expected.bytes > UpdateProtocol.APK_LIMIT || !UpdateProtocol.validHash(expected.digest)) {
            throw new IOException("APK 크기 정보 불일치");
        }
        try (InputStream input = new FileInputStream(file)) {
            String actual = UpdateProtocol.copyAndHash(input, DISCARD, UpdateProtocol.APK_LIMIT, expected.bytes);
            if (!UpdateProtocol.equalHash(expected.digest, actual)) throw new IOException("APK 체크섬 불일치");
        }
        PackageInfo current = installed(c);
        PackageInfo next = c.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), signingFlags());
        if (next == null || !c.getPackageName().equals(next.packageName) ||
                versionCode(next) != expected.code || !expected.name.equals(next.versionName) ||
                !UpdateProtocol.newer(versionCode(current), expected.code)) {
            throw new IOException("APK 패키지/버전 불일치");
        }
        Set<String> existing = signers(current), replacement = signers(next);
        if (existing.isEmpty() || !existing.equals(replacement)) {
            throw new SignatureMismatch();
        }
    }

    private static void clearPending(Context c) {
        prefs(c).edit().remove("code").remove("name").remove("bytes").remove("sha").apply();
        File[] downloaded = directory(c).listFiles((dir, name) -> name.matches("[0-9]+-[a-fA-F0-9]{64}\\.apk"));
        if (downloaded != null) for (File file : downloaded) file.delete();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTICE);
    }

    private static Pending pending(Context c) {
        SharedPreferences p = prefs(c);
        Pending value = new Pending(p.getLong("code", 0), p.getString("name", ""),
                p.getLong("bytes", 0), p.getString("sha", ""));
        if (value.code == 0) return null;
        try {
            if (!UpdateProtocol.validHash(value.digest)) throw new IOException("APK 체크섬 오류");
            verify(c, apk(c, value), value);
            return value;
        } catch (Exception invalid) {
            clearPending(c);
            return null;
        }
    }

    // Called only for the fixed API URL or an exact canonical asset URL established below.
    // No device key or Notion token goes to GitHub. All redirects remain HTTPS on GitHub's asset CDN.
    private static HttpsURLConnection open(String start, boolean asset) throws IOException {
        String location = start;
        for (int i = 0; i < 5; i++) {
            HttpsURLConnection connection = (HttpsURLConnection) new URL(location).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(35000);
            connection.setRequestProperty("User-Agent", "AI-Crew-Board-Android");
            connection.setRequestProperty("Accept", asset ? "application/octet-stream" : "application/vnd.github+json");
            int code;
            try { code = connection.getResponseCode(); }
            catch (IOException failure) { connection.disconnect(); throw failure; }
            if (code == 200) return connection;
            String next = connection.getHeaderField("Location");
            connection.disconnect();
            if (code == 404 && !asset) throw new NoRelease();
            if (!asset || code < 300 || code >= 400 || !UpdateProtocol.allowedRedirect(next)) {
                throw new IOException("업데이트 서버 응답 오류");
            }
            location = next;
        }
        throw new IOException("업데이트 다운로드 리다이렉트 오류");
    }

    private static byte[] smallDownload(String url, long expected, boolean asset) throws IOException {
        HttpsURLConnection connection = open(url, asset);
        try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            UpdateProtocol.copyAndHash(input, output, UpdateProtocol.METADATA_LIMIT, expected);
            return output.toByteArray();
        } finally { connection.disconnect(); }
    }

    private static JSONObject asset(JSONArray assets, String tag, String name, long limit) throws Exception {
        JSONObject match = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject item = assets.getJSONObject(i);
            if (!name.equals(item.optString("name"))) continue;
            if (match != null) throw new IOException("중복 업데이트 파일");
            match = item;
        }
        if (match == null || !UpdateProtocol.canonicalAsset(match.optString("browser_download_url"), tag, name) ||
                match.optLong("size") <= 0 || match.optLong("size") > limit ||
                !"uploaded".equals(match.optString("state"))) {
            throw new IOException("업데이트 파일 정보 오류");
        }
        return match;
    }

    private static void download(Context c, JSONObject asset, Pending value) throws Exception {
        File dir = directory(c);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("저장소 오류");
        File temporary = new File(dir, "pending-download.apk");
        HttpsURLConnection connection = open(asset.getString("browser_download_url"), true);
        try {
            try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(temporary)) {
                String checksum = UpdateProtocol.copyAndHash(input, output, UpdateProtocol.APK_LIMIT, value.bytes);
                if (!UpdateProtocol.equalHash(value.digest, checksum)) throw new IOException("APK 체크섬 불일치");
            }
            verify(c, temporary, value);
            if (!temporary.renameTo(apk(c, value))) throw new IOException("APK 저장 실패");
            if (!prefs(c).edit().putLong("code", value.code).putString("name", value.name)
                    .putLong("bytes", value.bytes).putString("sha", value.digest).commit()) {
                clearPending(c);
                throw new IOException("업데이트 기록 저장 실패");
            }
        } finally {
            connection.disconnect();
            temporary.delete();
        }
    }

    private static Result check(Context c, boolean force) {
        Pending prior = pending(c);
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        long last = p.getLong("attempt", 0);
        long interval = p.getBoolean("last_success", false) ? INTERVAL : RETRY;
        if (!force && now >= last && now - last < interval) {
            return new Result(prior, prior != null ? "버전 " + prior.name + " 설치 대기" :
                    (p.getBoolean("last_success", false) ? "업데이트 확인 완료" : "최근 업데이트 확인 실패 · 다시 확인"));

        }
        p.edit().putLong("attempt", now).putBoolean("last_success", false).apply();
        try {
            JSONObject release = new JSONObject(new String(smallDownload(UpdateProtocol.RELEASE_URL, -1, false),
                    StandardCharsets.UTF_8));
            String tag = release.getString("tag_name");
            if (!UpdateProtocol.validTag(tag) || release.optBoolean("draft") || release.optBoolean("prerelease"))
                throw new IOException("정식 릴리스가 아닙니다");
            JSONArray assets = release.getJSONArray("assets");
            JSONObject info = asset(assets, tag, UpdateProtocol.MANIFEST, UpdateProtocol.METADATA_LIMIT);
            JSONObject apkAsset = asset(assets, tag, UpdateProtocol.APK, UpdateProtocol.APK_LIMIT);
            byte[] manifestBytes = smallDownload(info.getString("browser_download_url"), info.getLong("size"), true);
            validateApiDigest(info, UpdateProtocol.hash(manifestBytes));
            JSONObject manifest = new JSONObject(new String(manifestBytes, StandardCharsets.UTF_8));
            Pending value = new Pending(manifest.getLong("versionCode"), manifest.getString("versionName"),
                    manifest.getLong("bytes"), manifest.getString("sha256"));
            if (!c.getPackageName().equals(manifest.getString("packageName")) ||
                    !tag.equals("v" + value.name) || !UpdateProtocol.APK.equals(manifest.getString("apk")) ||
                    !UpdateProtocol.validHash(value.digest) || value.code < 1 || value.code > Integer.MAX_VALUE ||
                    value.bytes != apkAsset.getLong("size")) throw new IOException("업데이트 매니페스트 불일치");
            validateApiDigest(apkAsset, value.digest);
            if (!UpdateProtocol.newer(versionCode(installed(c)), value.code)) {
                clearPending(c);
                p.edit().putBoolean("last_success", true).apply();
                return new Result(null, "최신 버전 사용 중");
            }
            if (prior == null || prior.code != value.code || !UpdateProtocol.equalHash(prior.digest, value.digest)) {
                download(c, apkAsset, value);
            }
            p.edit().putBoolean("last_success", true).apply();
            return new Result(value, "버전 " + value.name + " 설치 대기");
        } catch (NoRelease notYet) {
            p.edit().putBoolean("last_success", true).apply();
            return new Result(prior, prior == null ? "공개된 업데이트 없음" : "버전 " + prior.name + " 설치 대기");
        } catch (SignatureMismatch error) {
            return new Result(null, "앱 서명이 다릅니다 · 처음 한 번 정식 APK를 재설치해 주세요");
        } catch (Exception error) {
            // Avoid putting private URLs, redirect tokens or remote response content in UI/logs.
            return new Result(prior, prior != null ? "다운로드 완료 · 최신 확인 실패"
                    : "업데이트 확인 실패 · 연결 및 릴리스 설정 확인");
        }
    }

    private static void validateApiDigest(JSONObject asset, String actual) throws Exception {
        String githubDigest = asset.optString("digest", "");
        if (!githubDigest.isEmpty() && !"null".equals(githubDigest) &&
                (!githubDigest.startsWith("sha256:") ||
                        !UpdateProtocol.equalHash(githubDigest.substring(7), actual))) {
            throw new IOException("GitHub 체크섬 불일치");
        }
    }

    static void checkBackground(Context context) {
        Context app = context.getApplicationContext();
        Result result = check(app, false);
        if (result.pending != null) notifyReady(app, result.pending);
    }

    public static void checkForeground(Activity activity, TextView status, boolean force) {
        if (!foregroundCheck.compareAndSet(false, true)) return;
        status.setText("앱 업데이트 확인 중…");
        EXECUTOR.execute(() -> {
            Result result = check(activity.getApplicationContext(), force);
            activity.runOnUiThread(() -> {
                foregroundCheck.set(false);
                if (activity.isFinishing() || activity.isDestroyed()) return;
                status.setText(result.message);
                if (result.pending != null) askInstall(activity, result.pending);
            });
        });
    }

    private static void notifyReady(Context c, Pending value) {
        if (Build.VERSION.SDK_INT >= 33 &&
                c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "앱 업데이트", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(c, MainActivity.class).setAction(ACTION_INSTALL)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent target = PendingIntent.getActivity(c, NOTICE, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            nm.notify(NOTICE, new Notification.Builder(c, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("AI 업무 위젯 업데이트 준비 완료")
                    .setContentText("버전 " + value.name + " · 탭하여 설치")
                    .setContentIntent(target).setAutoCancel(true).build());
        } catch (SecurityException permissionRevoked) { /* Notification permission changed. */ }
    }

    private static void askInstall(Activity activity, Pending value) {
        new AlertDialog.Builder(activity).setTitle("새 버전 " + value.name)
                .setMessage("검증된 APK 다운로드가 완료되었습니다. 안드로이드 설치 화면에서 업데이트를 확인하세요.")
                .setPositiveButton("설치", (d, w) -> installPending(activity))
                .setNegativeButton("나중에", null).show();
    }

    public static void installPending(Activity activity) {
        EXECUTOR.execute(() -> {
            Pending verified = pending(activity.getApplicationContext());
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (verified == null) {
                    Toast.makeText(activity, "검증된 업데이트가 없습니다. 다시 확인해 주세요.", Toast.LENGTH_LONG).show();
                    return;
                }
                if (!activity.getPackageManager().canRequestPackageInstalls()) {
                    new AlertDialog.Builder(activity).setTitle("앱 설치 권한 필요")
                            .setMessage("이 앱의 '출처를 알 수 없는 앱 설치 허용'을 설정한 뒤 돌아오세요.")
                            .setPositiveButton("설정", (d, w) -> {
                                try {
                                    activity.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                            Uri.parse("package:" + activity.getPackageName())), INSTALL_SETTINGS);
                                } catch (Exception failure) {
                                    Toast.makeText(activity, "설정에서 이 앱 설치 권한을 확인해 주세요.", Toast.LENGTH_LONG).show();
                                }
                            }).setNegativeButton("취소", null).show();
                    return;
                }
                try {
                    Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".updates", apk(activity, verified));
                    Intent install = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    install.setClipData(ClipData.newRawUri("APK", uri));
                    activity.startActivity(install);
                } catch (Exception failure) {
                    Toast.makeText(activity, "설치 화면을 열 수 없습니다. 설치 권한을 확인하세요.", Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    public static void onInstallSettingsReturn(Activity activity) {
        if (activity.getPackageManager().canRequestPackageInstalls()) installPending(activity);
    }
}

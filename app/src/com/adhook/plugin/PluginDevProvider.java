package com.adhook.plugin;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import com.adhook.core.AdHookLog;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * ADB-only developer endpoint for updating an already-installed, same-signature plugin package.
 *
 * <p>Security invariants:
 * <ul>
 *   <li>Only {@link Process#SHELL_UID} ({@code 2000}) and {@link Process#ROOT_UID} ({@code 0}) may
 *       open staging pipes or invoke {@link #call}; every regular app UID is rejected immediately.</li>
 *   <li>Both {@code developer_mode} and {@code adb_install_enabled} must be active.</li>
 *   <li>First-time plugin installation, unsigned packages, and key changes are always rejected by
 *       {@link PluginInstaller#preflightAdbUpdate(File)}.</li>
 * </ul>
 */
public class PluginDevProvider extends ContentProvider {

    public static final String AUTHORITY = "com.adhook.plugin.dev";
    public static final Uri CONTENT_URI = Uri.parse("content://" + AUTHORITY);
    public static final String PATH_STAGING = "staging";
    public static final String METHOD_STATUS = "status";
    public static final String METHOD_UPDATE_PLUGIN = "updatePlugin";
    public static final String EXTRA_WAIT_PUBLISH_MS = "waitPublishMs";

    private static final String DEFAULT_TOKEN = "default";
    private static final Pattern TOKEN_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    private static final long STAGING_TTL_MS = 10L * 60L * 1000L;
    private static final int MAX_STAGED_FILES = 8;
    private static final int DEFAULT_WAIT_PUBLISH_MS = 2_500;
    private static final int MAX_WAIT_PUBLISH_MS = 10_000;

    private static final ExecutorService PIPE_IO = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "adhook-adb-plugin-staging");
        thread.setDaemon(true);
        return thread;
    });

    private final Map<String, StagingSession> sessions = new ConcurrentHashMap<>();

    private static final class StagingSession {
        final File file;
        final CountDownLatch done = new CountDownLatch(1);
        volatile InstallError streamError;
        volatile long bytesWritten;

        StagingSession(File file) {
            this.file = file;
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!isAllowedCaller(callingUid())) {
            throw new SecurityException("Only ADB shell or root may stage plugin packages");
        }
        Context context = getContext();
        if (context == null || uri == null) {
            throw new FileNotFoundException("Provider unavailable");
        }
        if (!"w".equals(mode) && !"wt".equals(mode)) {
            throw new SecurityException("Staging URI is write-only");
        }
        if (!PluginDeveloperSettings.isAdbInstallEnabled(context)) {
            throw new SecurityException(describeError(InstallError.ADB_INSTALL_DISABLED, null));
        }
        String token = resolveStagingUriToken(uri);
        if (token == null) {
            throw new FileNotFoundException("Invalid staging path; expected /staging or /staging/<token>");
        }

        File stagingDir = stagingDirectory(context);
        pruneStaleStagingFiles(stagingDir);
        File target = new File(stagingDir,
                "adb-" + token + "-" + System.currentTimeMillis() + "-" + UUID.randomUUID() + ".zip");
        ParcelFileDescriptor[] pipe;
        try {
            pipe = ParcelFileDescriptor.createPipe();
        } catch (IOException failure) {
            throw new FileNotFoundException("Unable to open staging pipe");
        }

        ParcelFileDescriptor readEnd = pipe[0];
        ParcelFileDescriptor writeEnd = pipe[1];
        StagingSession session = new StagingSession(target);
        StagingSession replaced = sessions.put(token, session);
        if (replaced != null) {
            replaced.file.delete();
        }

        PIPE_IO.execute(() -> drainPipeToStaging(readEnd, session));
        return writeEnd;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle result = new Bundle();
        Context context = getContext();
        if (context == null || method == null || !isAllowedCaller(callingUid())) {
            return result;
        }
        try {
            switch (method) {
                case METHOD_STATUS -> populateStatus(context, result);
                case METHOD_UPDATE_PLUGIN -> handleUpdatePlugin(context, arg, extras, result);
                default -> populateFailure(result, "UNKNOWN_METHOD", "不支持的方法：" + method);
            }
        } catch (Throwable failure) {
            AdHookLog.w("[PluginDevProvider] Failed call: " + failure.getClass().getSimpleName());
            populateFailure(result, InstallError.STORAGE_FAILURE.name(), "ADB 插件更新异常");
        }
        return result;
    }

    private void populateStatus(Context context, Bundle result) {
        PluginArtifactPublisher.State pub = PluginArtifactPublisher.getState();
        result.putBoolean("ok", true);
        result.putBoolean("developerMode", PluginDeveloperSettings.isDeveloperMode(context));
        result.putBoolean("adbInstallEnabled", PluginDeveloperSettings.isAdbInstallEnabled(context));
        result.putBoolean("serviceAvailable", pub.serviceAvailable);
        result.putInt("installedCount", PluginStore.get(context).count());
    }

    private void handleUpdatePlugin(Context context, String arg, Bundle extras, Bundle result) {
        String token = resolveCallToken(arg);
        if (token == null) {
            populateFailure(result, InstallError.INVALID_ZIP.name(), "暂存标识格式无效");
            return;
        }
        StagingSession session = sessions.remove(token);
        if (!PluginDeveloperSettings.isAdbInstallEnabled(context)) {
            if (session != null) session.file.delete();
            populateFailure(result, InstallError.ADB_INSTALL_DISABLED.name(),
                    describeError(InstallError.ADB_INSTALL_DISABLED, null));
            return;
        }
        if (session == null) {
            populateFailure(result, InstallError.INVALID_ZIP.name(),
                    "未找到已写入的插件包；请先通过 content write 写入暂存流");
            return;
        }

        File stagedFile = session.file;
        try {
            if (!awaitStagingCompletion(session)) {
                populateFailure(result, InstallError.STORAGE_FAILURE.name(), "等待插件包流写入完成超时");
                return;
            }
            if (session.streamError != null) {
                populateFailure(result, session.streamError.name(),
                        describeError(session.streamError, null));
                return;
            }
            if (session.bytesWritten <= 0L || !stagedFile.isFile()) {
                populateFailure(result, InstallError.INVALID_ZIP.name(),
                        describeError(InstallError.INVALID_ZIP, null));
                return;
            }

            PluginInstaller installer = new PluginInstaller(context, baseVersionCode());
            PluginPreflight preflight = installer.preflightAdbUpdate(stagedFile);
            if (!preflight.isOk()) {
                InstallError error = preflight.blockingError() != null
                        ? preflight.blockingError() : InstallError.INVALID_ZIP;
                populateFailure(result, error.name(), describeError(error, preflight.message));
                return;
            }

            InstallError installed = installer.installAdbUpdate(preflight, stagedFile, "adb");
            if (!installed.isOk()) {
                populateFailure(result, installed.name(), describeError(installed, null));
                return;
            }

            int waitPublishMs = resolveWaitPublishMs(extras);
            PluginArtifactPublisher.State pub = publishAndAwait(context, waitPublishMs);
            PluginManifest manifest = preflight.manifest;
            result.putBoolean("ok", true);
            result.putString("code", InstallError.OK.name());
            result.putString("id", manifest.getId());
            result.putString("version", manifest.getVersion());
            result.putInt("versionCode", manifest.getVersionCode());
            result.putBoolean("alreadyInstalled", preflight.alreadyInstalled);
            result.putString("targets", joinTargets(manifest.getTargets()));
            result.putBoolean("published", pub.isConfirmed());
            result.putBoolean("serviceAvailable", pub.serviceAvailable);
            result.putString("publicationError", pub.error != null ? pub.error : "");
            result.putString("message", pub.isConfirmed()
                    ? "插件已通过 ADB 更新并同步远端载荷；已运行的目标应用需强退重开生效"
                    : "插件已更新到本地目录，远端载荷状态："
                        + (pub.error != null ? pub.error : "PENDING")
                        + "；已运行的目标应用需强退重开生效");
        } finally {
            stagedFile.delete();
        }
    }

    private static void drainPipeToStaging(ParcelFileDescriptor readEnd, StagingSession session) {
        long total = 0L;
        try (ParcelFileDescriptor pfd = readEnd;
             FileInputStream input = new FileInputStream(pfd.getFileDescriptor());
             FileOutputStream output = new FileOutputStream(session.file)) {
            byte[] buffer = new byte[64 * 1024];
            while (true) {
                int read = input.read(buffer);
                if (read < 0) break;
                if (read == 0) continue;
                total += read;
                if (total > PluginConstants.MAX_ZIP_BYTES) {
                    session.streamError = InstallError.INVALID_ZIP;
                    break;
                }
                output.write(buffer, 0, read);
            }
            if (session.streamError == null) {
                output.flush();
                output.getFD().sync();
                session.bytesWritten = total;
            }
        } catch (IOException failure) {
            session.streamError = InstallError.STORAGE_FAILURE;
        } finally {
            if (session.streamError != null) {
                session.file.delete();
            }
            session.done.countDown();
        }
    }

    private static boolean awaitStagingCompletion(StagingSession session) {
        try {
            return session.done.await(10L, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static PluginArtifactPublisher.State publishAndAwait(Context context, int waitMs) {
        if (waitMs <= 0) {
            PluginArtifactPublisher.initialize(context);
            return PluginArtifactPublisher.getState();
        }
        CountDownLatch latch = new CountDownLatch(1);
        Runnable listener = () -> {
            PluginArtifactPublisher.State current = PluginArtifactPublisher.getState();
            if (current.isConfirmed() || (current.error != null && !"PENDING".equals(current.error))) {
                latch.countDown();
            }
        };
        PluginArtifactPublisher.addStateListener(listener);
        try {
            PluginArtifactPublisher.initialize(context);
            PluginArtifactPublisher.State immediate = PluginArtifactPublisher.getState();
            if (!immediate.isConfirmed() && (immediate.error == null || "PENDING".equals(immediate.error))) {
                try {
                    latch.await(waitMs, TimeUnit.MILLISECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            return PluginArtifactPublisher.getState();
        } finally {
            PluginArtifactPublisher.removeStateListener(listener);
        }
    }

    private static int resolveWaitPublishMs(Bundle extras) {
        if (extras == null || !extras.containsKey(EXTRA_WAIT_PUBLISH_MS)) {
            return DEFAULT_WAIT_PUBLISH_MS;
        }
        @SuppressWarnings("deprecation")
        Object raw = extras.get(EXTRA_WAIT_PUBLISH_MS);
        if (!(raw instanceof Integer value)) {
            return DEFAULT_WAIT_PUBLISH_MS;
        }
        return Math.max(0, Math.min(MAX_WAIT_PUBLISH_MS, value));
    }

    static boolean isAllowedCaller(int uid) {
        return uid == Process.SHELL_UID || uid == Process.ROOT_UID;
    }

    int callingUid() {
        return Binder.getCallingUid();
    }

    int baseVersionCode() {
        return com.adhook.BuildConfig.VERSION_CODE;
    }

    private static String resolveStagingUriToken(Uri uri) {
        List<String> segments = uri.getPathSegments();
        if (segments == null || segments.isEmpty() || segments.size() > 2) return null;
        if (!PATH_STAGING.equals(segments.get(0))) return null;
        if (segments.size() == 1) return DEFAULT_TOKEN;
        String token = segments.get(1);
        return isValidToken(token) ? token : null;
    }

    private static String resolveCallToken(String arg) {
        if (arg == null || arg.trim().isEmpty()) return DEFAULT_TOKEN;
        String trimmed = arg.trim();
        return isValidToken(trimmed) ? trimmed : null;
    }

    private static boolean isValidToken(String token) {
        return token != null && TOKEN_PATTERN.matcher(token).matches();
    }

    private static File stagingDirectory(Context context) {
        Context app = context.getApplicationContext();
        File cache = (app != null ? app : context).getCacheDir();
        File directory = new File(cache, "adb-plugin-staging");
        PluginFiles.ensureDirectory(directory);
        return directory;
    }

    private static void pruneStaleStagingFiles(File stagingDir) {
        File[] files = stagingDir.listFiles();
        if (files == null || files.length == 0) return;
        long cutoff = System.currentTimeMillis() - STAGING_TTL_MS;
        int remaining = 0;
        for (File file : files) {
            if (!file.isFile()) continue;
            if (file.lastModified() < cutoff) {
                file.delete();
            } else {
                remaining++;
            }
        }
        if (remaining >= MAX_STAGED_FILES) {
            File[] fresh = stagingDir.listFiles();
            if (fresh == null) return;
            java.util.Arrays.sort(fresh, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            int toDelete = fresh.length - MAX_STAGED_FILES + 1;
            for (int i = 0; i < fresh.length && toDelete > 0; i++) {
                if (fresh[i].isFile() && fresh[i].delete()) {
                    toDelete--;
                }
            }
        }
    }

    private static String joinTargets(List<PluginTarget> targets) {
        if (targets == null || targets.isEmpty()) return "";
        Set<String> packages = new LinkedHashSet<>();
        for (PluginTarget target : targets) {
            if (target != null) packages.addAll(target.coveredPackages());
        }
        return String.join(",", packages);
    }

    private static void populateFailure(Bundle result, String code, String message) {
        result.putBoolean("ok", false);
        result.putString("code", code != null ? code : InstallError.INVALID_ZIP.name());
        result.putString("message", message != null ? message : "操作失败");
    }

    static String describeError(InstallError error, String detail) {
        if (detail != null && !detail.trim().isEmpty()) return detail.trim();
        if (error == null) return "插件包校验失败";
        return switch (error) {
            case OK -> "操作成功";
            case ADB_INSTALL_DISABLED -> "未开启允许 ADB 推包安装；请先在插件设置开启开发者模式与允许 ADB 推包安装";
            case NOT_INSTALLED -> "该插件尚未安装；首次安装必须在手机端手动导入并确认发布者信任";
            case INSTALLED_UNSIGNED -> "已安装的插件无发布者签名记录，无法校验同一签名；请先手动安装签名版本";
            case UNSIGNED -> "ADB 更新拒绝未签名插件包；请使用与已安装版本相同的发布者密钥签名";
            case BAD_SIGNATURE -> "插件包签名校验失败";
            case UNTRUSTED_PUBLISHER -> "该插件发布者尚未处于受信任钉扎状态；请在手机端手动确认信任";
            case PUBLISHER_CHANGED -> "插件包签名与已安装版本不一致，已阻止更新";
            case ABI_MISMATCH -> "插件 ABI 与当前 ADHook 底座不兼容";
            case BASE_TOO_OLD -> "插件要求更高版本的 ADHook 底座";
            case CONFLICT -> "更新后的目标应用与其它已安装插件冲突";
            case DOWNGRADE -> "不能降级更新：已安装更高版本";
            case SAME_VERSION_DIFFERENT_HASH -> "版本号相同但插件内容不同，已阻止覆盖";
            case STORAGE_FAILURE -> "本地存储读写失败";
            case STORE_UNHEALTHY -> "插件安装或信任记录异常，已暂停写入";
            case INVALID_MANIFEST -> "插件清单无效";
            default -> "插件包无效、已损坏或超过体积上限";
        };
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}

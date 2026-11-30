package com.adhook.config;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;

import com.adhook.config.security.ConfigInputPolicy;
import com.adhook.config.security.RuntimeStatsMetadata;
import com.adhook.config.security.RuntimeStatsPolicy;
import com.adhook.config.security.StatsRateLimiter;
import com.adhook.core.AdHookLog;

/**
 * Fallback telemetry receiver for hosts without Android 11+ package visibility to
 * {@link ConfigProvider}. Explicit component broadcasts bypass package visibility,
 * while the attached {@link PendingIntent} token proves the caller's package and UID.
 */
public final class RuntimeStatsReceiver extends BroadcastReceiver {

    public static final String ACTION_REPORT_RUNTIME_STATS = "com.adhook.action.REPORT_RUNTIME_STATS";
    public static final String EXTRA_PACKAGE_NAME = "packageName";
    public static final String EXTRA_CALLER_TOKEN = "callerToken";

    private static final StatsRateLimiter STATS_LIMITER = new StatsRateLimiter();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !ACTION_REPORT_RUNTIME_STATS.equals(intent.getAction())) {
            return;
        }
        try {
            Bundle extras = intent.getExtras();
            if (extras == null) {
                return;
            }
            String packageName = string(extras, EXTRA_PACKAGE_NAME);
            if (!ConfigInputPolicy.isPackageName(packageName) || "com.adhook".equals(packageName)) {
                return;
            }
            PendingIntent token = callerToken(extras);
            if (token == null) {
                return;
            }
            String creatorPackage = token.getCreatorPackage();
            int creatorUid = token.getCreatorUid();
            if (creatorUid < 0 || !packageName.equals(creatorPackage)) {
                return;
            }
            if (!uidOwnsPackage(context, creatorUid, packageName)) {
                return;
            }

            boolean hasProcess = extras.containsKey("processName");
            boolean hasSession = extras.containsKey("sessionId");
            if (hasProcess != hasSession) {
                return;
            }
            String processName = string(extras, "processName");
            String sessionId = string(extras, "sessionId");
            if (hasProcess && !RuntimeStatsMetadata.isValid(packageName, processName, sessionId)) {
                return;
            }
            if (extras.containsKey("statsTruncated") && !(extras.get("statsTruncated") instanceof Boolean)) {
                return;
            }
            boolean truncated = bool(extras, "statsTruncated", false);
            RuntimeStatsPolicy.Snapshot stats = RuntimeStatsPolicy.parse(string(extras, "statsJson"));
            if (stats == null || !STATS_LIMITER.tryAcquire(creatorUid, SystemClock.elapsedRealtime())) {
                return;
            }

            ConfigManager manager = ConfigManager.getInstance(context.getApplicationContext());
            boolean success = hasProcess
                    ? manager.acceptRuntimeStats(packageName, stats, processName, sessionId, truncated)
                    : manager.acceptRuntimeStats(packageName, stats, truncated);
            if (success) {
                context.getContentResolver().notifyChange(
                        ConfigProvider.CONTENT_URI.buildUpon()
                                .appendPath("runtime-stats")
                                .appendPath(packageName)
                                .build(),
                        null);
            }
        } catch (Throwable failure) {
            AdHookLog.w("[RuntimeStatsReceiver] Rejected/failed broadcast: " + failure.getClass().getSimpleName());
        }
    }

    private static boolean uidOwnsPackage(Context context, int uid, String packageName) {
        String[] packages = context.getPackageManager().getPackagesForUid(uid);
        if (packages == null) {
            return false;
        }
        for (String owned : packages) {
            if (packageName.equals(owned)) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    private static PendingIntent callerToken(Bundle extras) {
        Object value = extras.get(EXTRA_CALLER_TOKEN);
        return value instanceof PendingIntent token ? token : null;
    }

    @SuppressWarnings("deprecation")
    private static String string(Bundle extras, String key) {
        Object value = extras.get(key);
        return value instanceof String text ? text : null;
    }

    @SuppressWarnings("deprecation")
    private static boolean bool(Bundle extras, String key, boolean fallback) {
        Object value = extras.get(key);
        return value instanceof Boolean flag ? flag : fallback;
    }
}

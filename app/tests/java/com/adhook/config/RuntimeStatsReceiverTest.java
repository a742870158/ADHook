package com.adhook.config;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Process;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class RuntimeStatsReceiverTest {

    @Test
    public void acceptsAuthenticatedHostBroadcastAndRejectsSpoofedPackage() {
        Context context = RuntimeEnvironment.getApplication();
        String hostPkg = "com.xueqiu.android";
        int uid = Process.myUid();

        ShadowPackageManager spm = Shadows.shadowOf(context.getPackageManager());
        spm.setPackagesForUid(uid, hostPkg);

        AtomicInteger notifications = new AtomicInteger();
        Uri expectedUri = ConfigProvider.CONTENT_URI.buildUpon()
                .appendPath("runtime-stats")
                .appendPath(hostPkg)
                .build();
        context.getContentResolver().registerContentObserver(expectedUri, false, new ContentObserver(null) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                if (expectedUri.equals(uri)) {
                    notifications.incrementAndGet();
                }
            }
        });

        RuntimeStatsReceiver receiver = new RuntimeStatsReceiver();

        // Missing token must be rejected
        Intent missingToken = new Intent(RuntimeStatsReceiver.ACTION_REPORT_RUNTIME_STATS);
        missingToken.putExtra(RuntimeStatsReceiver.EXTRA_PACKAGE_NAME, hostPkg);
        missingToken.putExtra("statsJson", "{\"states\":{\"xueqiu-splash\":\"OK\"},\"hits\":{\"xueqiu-splash\":1}}");
        receiver.onReceive(context, missingToken);
        assertEquals(0, notifications.get());

        // Token belonging to a different package must be rejected
        PendingIntent otherToken = PendingIntent.getBroadcast(context, 0, new Intent(), PendingIntent.FLAG_IMMUTABLE);
        Shadows.shadowOf(otherToken).setCreatorPackage("com.other.spoof");
        Intent spoofed = new Intent(RuntimeStatsReceiver.ACTION_REPORT_RUNTIME_STATS);
        spoofed.putExtra(RuntimeStatsReceiver.EXTRA_PACKAGE_NAME, hostPkg);
        spoofed.putExtra(RuntimeStatsReceiver.EXTRA_CALLER_TOKEN, otherToken);
        spoofed.putExtra("statsJson", "{\"states\":{\"xueqiu-splash\":\"OK\"},\"hits\":{\"xueqiu-splash\":1}}");
        receiver.onReceive(context, spoofed);
        assertEquals(0, notifications.get());

        // Matching creator package & UID must be accepted and notify observers
        PendingIntent validToken = PendingIntent.getBroadcast(context, 1, new Intent(), PendingIntent.FLAG_IMMUTABLE);
        Shadows.shadowOf(validToken).setCreatorPackage(hostPkg);
        spm.setPackagesForUid(validToken.getCreatorUid(), hostPkg);
        Intent valid = new Intent(RuntimeStatsReceiver.ACTION_REPORT_RUNTIME_STATS);
        valid.putExtra(RuntimeStatsReceiver.EXTRA_PACKAGE_NAME, hostPkg);
        valid.putExtra(RuntimeStatsReceiver.EXTRA_CALLER_TOKEN, validToken);
        valid.putExtra("processName", hostPkg);
        valid.putExtra("sessionId", "0123456789abcdef0123456789abcdef");
        valid.putExtra("statsTruncated", false);
        valid.putExtra("statsJson", "{\"states\":{\"xueqiu-splash\":\"OK\"},\"hits\":{\"xueqiu-splash\":2}}");
        receiver.onReceive(context, valid);

        assertTrue("Expected runtime stats observer notification", notifications.get() >= 1);
    }
}

package com.adhook.plugin;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Private console developer toggles ({@code adhook_plugin_dev}).
 *
 * <p>Deliberately excluded from configuration backups: restoring a backup must never enable
 * unsigned local imports or open the ADB plugin-update channel. Turning off developer mode
 * atomically turns off {@code adb_install_enabled} as well, and {@link #isAdbInstallEnabled}
 * requires both flags to be {@code true}.</p>
 */
public final class PluginDeveloperSettings {

    public static final String PREFS = "adhook_plugin_dev";
    public static final String KEY_DEVELOPER_MODE = "developer_mode";
    public static final String KEY_ADB_INSTALL_ENABLED = "adb_install_enabled";

    private static final Object LOCK = new Object();

    private PluginDeveloperSettings() {}

    public static boolean isDeveloperMode(Context context) {
        if (context == null) return false;
        synchronized (LOCK) {
            return prefs(context).getBoolean(KEY_DEVELOPER_MODE, false);
        }
    }

    /**
     * Persists developer mode; disabling it atomically disables ADB push-update as well so turning
     * developer mode back on later never silently re-exposes the ADB channel.
     */
    public static boolean setDeveloperMode(Context context, boolean enabled) {
        if (context == null) return false;
        synchronized (LOCK) {
            SharedPreferences.Editor editor = prefs(context).edit()
                    .putBoolean(KEY_DEVELOPER_MODE, enabled);
            if (!enabled) {
                editor.putBoolean(KEY_ADB_INSTALL_ENABLED, false);
            }
            return editor.commit();
        }
    }

    /** Requires both developer mode and the explicit ADB sub-switch to be enabled. */
    public static boolean isAdbInstallEnabled(Context context) {
        if (context == null) return false;
        synchronized (LOCK) {
            SharedPreferences sp = prefs(context);
            return sp.getBoolean(KEY_DEVELOPER_MODE, false)
                    && sp.getBoolean(KEY_ADB_INSTALL_ENABLED, false);
        }
    }

    /** Enables or disables ADB push-update; refuses to enable while developer mode is off. */
    public static boolean setAdbInstallEnabled(Context context, boolean enabled) {
        if (context == null) return false;
        synchronized (LOCK) {
            SharedPreferences sp = prefs(context);
            if (enabled && !sp.getBoolean(KEY_DEVELOPER_MODE, false)) {
                return false;
            }
            return sp.edit()
                    .putBoolean(KEY_ADB_INSTALL_ENABLED, enabled)
                    .commit();
        }
    }

    private static SharedPreferences prefs(Context context) {
        Context app = context.getApplicationContext();
        Context target = app != null ? app : context;
        return target.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

package com.mailssenger.core;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * User-facing settings that are not account credentials. Kept in their own
 * SharedPreferences file so logout does not reset notification preferences.
 */
public class Prefs {

    private static final String FILE = "mailssenger_settings";
    private static final String KEY_NOTIFICATIONS = "notifications_enabled";
    private static final String KEY_SOUND = "sound_enabled";
    private static final String KEY_BACKGROUND_SYNC = "background_sync_enabled";
    private static final String KEY_SHOW_AVATARS = "show_avatars";
    private static final String KEY_LAST_SYNC = "last_sync_time";
    private static final String KEY_PERMISSION_ASKED = "notification_permission_asked";

    private final SharedPreferences sp;

    public Prefs(Context context) {
        sp = context.getApplicationContext()
                .getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public boolean isNotificationsEnabled() {
        return sp.getBoolean(KEY_NOTIFICATIONS, true);
    }

    public void setNotificationsEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_NOTIFICATIONS, enabled).apply();
    }

    public boolean isSoundEnabled() {
        return sp.getBoolean(KEY_SOUND, true);
    }

    public void setSoundEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_SOUND, enabled).apply();
    }

    public boolean isBackgroundSyncEnabled() {
        return sp.getBoolean(KEY_BACKGROUND_SYNC, true);
    }

    public void setBackgroundSyncEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_BACKGROUND_SYNC, enabled).apply();
    }

    public boolean isShowAvatars() {
        return sp.getBoolean(KEY_SHOW_AVATARS, true);
    }

    public void setShowAvatars(boolean enabled) {
        sp.edit().putBoolean(KEY_SHOW_AVATARS, enabled).apply();
    }

    public long getLastSyncTime() {
        return sp.getLong(KEY_LAST_SYNC, 0L);
    }

    public void setLastSyncTime(long time) {
        sp.edit().putLong(KEY_LAST_SYNC, time).apply();
    }

    public boolean isNotificationPermissionAsked() {
        return sp.getBoolean(KEY_PERMISSION_ASKED, false);
    }

    public void setNotificationPermissionAsked(boolean asked) {
        sp.edit().putBoolean(KEY_PERMISSION_ASKED, asked).apply();
    }
}

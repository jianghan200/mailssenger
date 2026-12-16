package com.mailssenger.core;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.mailssenger.R;
import com.mailssenger.activity.MainActivity;

/**
 * Single place that builds and cancels the "new mail" notification. Android 8+
 * needs a channel; a silent channel is used when the user disabled sound.
 */
public final class NotificationHelper {

    public static final int NOTIFICATION_ID = 1001;

    private static final String CHANNEL_SOUND = "new_mail_sound";
    private static final String CHANNEL_SILENT = "new_mail_silent";

    private NotificationHelper() {
    }

    public static void createChannels(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) {
            return;
        }
        NotificationChannel sound = new NotificationChannel(CHANNEL_SOUND,
                context.getString(R.string.notification_channel_new_mail),
                NotificationManager.IMPORTANCE_DEFAULT);
        sound.setDescription(context.getString(R.string.notification_channel_new_mail_desc));
        sound.enableVibration(true);
        manager.createNotificationChannel(sound);

        NotificationChannel silent = new NotificationChannel(CHANNEL_SILENT,
                context.getString(R.string.notification_channel_new_mail_silent),
                NotificationManager.IMPORTANCE_LOW);
        silent.setDescription(context.getString(R.string.notification_channel_new_mail_desc));
        silent.setSound(null, null);
        silent.enableVibration(false);
        manager.createNotificationChannel(silent);
    }

    public static void notifyNewMail(Context context, int count) {
        notifyNewMail(context, count, "");
    }

    public static void notifyNewMail(Context context, int count, String mailId) {
        if (count <= 0) {
            return;
        }
        Prefs prefs = new Prefs(context);
        if (!prefs.isNotificationsEnabled()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        createChannels(context);

        Intent intent = new Intent(context, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (mailId != null && !mailId.trim().isEmpty()) {
            intent.putExtra(MainActivity.EXTRA_OPEN_MAIL_ID, mailId);
        }
        PendingIntent contentIntent = PendingIntent.getActivity(context, NOTIFICATION_ID, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String channel = prefs.isSoundEnabled() ? CHANNEL_SOUND : CHANNEL_SILENT;
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.notify_newmessage)
                .setContentTitle(context.getString(R.string.notification_new_mail_title, count))
                .setContentText(context.getString(R.string.notification_new_mail_text))
                .setNumber(count)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true);
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build());
        } catch (SecurityException ignored) {
            // Permission revoked between the check above and notify(); nothing to do.
        }
    }

    public static void cancelNewMail(Context context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
    }

    /** Explains a denied POST_NOTIFICATIONS request and offers system settings. */
    public static void showPermissionDeniedDialog(Context context) {
        if (context == null) {
            return;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.notification_permission_denied_title)
                .setMessage(R.string.notification_permission_denied_message)
                .setPositiveButton(R.string.notification_open_settings,
                        (dialog, which) -> openNotificationSettings(context))
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private static void openNotificationSettings(Context context) {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + context.getPackageName()));
            }
            if (!(context instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
        } catch (Exception ignored) {
            // Some OEM builds do not expose a notification settings screen.
        }
    }
}

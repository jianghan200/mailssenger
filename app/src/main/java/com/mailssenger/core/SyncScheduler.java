package com.mailssenger.core;

import android.content.Context;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

/**
 * Schedules the periodic background mail check with WorkManager. The system
 * batches this work across Doze/App Standby; 15 minutes is WorkManager's
 * minimum periodic interval.
 */
public final class SyncScheduler {

    public static final String WORK_NAME = "mailssenger-mail-sync";
    private static final long INTERVAL_MINUTES = 15L;

    private SyncScheduler() {
    }

    public static void scheduleIfEnabled(Context context) {
        Context app = context.getApplicationContext();
        Prefs prefs = new Prefs(app);
        AccountStore accountStore = new AccountStore(app);
        if (!prefs.isBackgroundSyncEnabled() || !accountStore.isLoggedIn()) {
            cancel(app);
            return;
        }
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                SyncWorker.class, INTERVAL_MINUTES, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setInitialDelay(INTERVAL_MINUTES, TimeUnit.MINUTES)
                .build();
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request);
    }

    public static void cancel(Context context) {
        WorkManager.getInstance(context.getApplicationContext()).cancelUniqueWork(WORK_NAME);
    }
}

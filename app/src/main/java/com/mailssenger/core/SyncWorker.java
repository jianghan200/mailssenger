package com.mailssenger.core;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.mailssenger.CommonApplication;
import com.mailssenger.data.MailRepository;

/**
 * Background mail check executed by WorkManager. The repository is created by
 * the Application before any worker runs, so this reuses the same database.
 */
public class SyncWorker extends Worker {

    public SyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        CommonApplication app = CommonApplication.getInstance();
        if (app == null) {
            return Result.success();
        }
        MailRepository repository = app.getRepository();
        if (!repository.isLoggedIn() || !repository.getPrefs().isBackgroundSyncEnabled()) {
            return Result.success();
        }
        MailRepository.SyncResult result = repository.syncNow(true);
        if (result.success) {
            return Result.success();
        }
        if (MailRepository.ERR_NETWORK.equals(result.code)) {
            return Result.retry();
        }
        if (MailRepository.ERR_AUTH.equals(result.code)) {
            // Credentials are wrong/expired; retrying with the same password
            // only drains the battery. The user sees the error on next sync.
            return Result.failure();
        }
        return Result.success();
    }
}

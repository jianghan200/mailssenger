package com.mailssenger;

import android.app.Application;

import com.mailssenger.core.NotificationHelper;
import com.mailssenger.core.SyncScheduler;
import com.mailssenger.data.MailRepository;

/**
 * Application entry point. It owns the single repository instance used by all
 * activities and by WorkManager workers, creates notification channels and
 * (when an account is signed in) schedules the periodic background sync.
 */
public class CommonApplication extends Application {

    private static CommonApplication instance;
    private MailRepository repository;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        NotificationHelper.createChannels(this);
        repository = new MailRepository(this);
        SyncScheduler.scheduleIfEnabled(this);
    }

    public static CommonApplication getInstance() {
        return instance;
    }

    public MailRepository getRepository() {
        return repository;
    }
}

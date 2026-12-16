package com.mailssenger.activity;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ListView;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.mailssenger.R;
import com.mailssenger.adapter.RecentAdapter;
import com.mailssenger.core.NotificationHelper;
import com.mailssenger.search.MySearchableActivity;
import com.mailssenger.util.ErrorUtil;
import com.mailssenger.util.T;

/**
 * Inbox as chat-style conversations. Conversations are derived from stored
 * mail; there is no separate conversation table to keep in sync anymore.
 */
public class MainActivity extends BaseActivity {

    private static final int REQUEST_NOTIFICATIONS = 501;
    private static final long AUTO_SYNC_STALE_MS = 5 * 60 * 1000L;

    private ListView listView;
    private View emptyContainer;
    private RecentAdapter adapter;
    private boolean syncing = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        setTitle(R.string.app_name);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(false);
            getSupportActionBar().setHomeButtonEnabled(false);
        }
        listView = findViewById(R.id.conv_listview);
        emptyContainer = findViewById(R.id.conv_empty_container);
        adapter = new RecentAdapter(this);
        listView.setAdapter(adapter);
        listView.setEmptyView(emptyContainer);
        loadConversations();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!requireLoginOrFinish()) {
            return;
        }
        loadConversations();
        NotificationHelper.cancelNewMail(this);
        maybeAskNotificationPermission();
        long lastSync = prefs.getLastSyncTime();
        if (!syncing && (lastSync == 0
                || System.currentTimeMillis() - lastSync > AUTO_SYNC_STALE_MS)) {
            sync(false);
        }
    }

    private void loadConversations() {
        adapter.setData(repository.getConversations());
    }

    private void maybeAskNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        if (!prefs.isNotificationsEnabled() || prefs.isNotificationPermissionAsked()) {
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        prefs.setNotificationPermissionAsked(true);
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
    }

    private void sync(boolean announce) {
        if (syncing || !repository.isLoggedIn()) {
            return;
        }
        syncing = true;
        if (announce) {
            T.showShort(this, R.string.sync_checking);
        }
        repository.syncAsync(false, result -> {
            syncing = false;
            if (isFinishing()) {
                return;
            }
            if (!result.success) {
                if (announce) {
                    T.showLong(this, getString(R.string.sync_failed) + "\n"
                            + ErrorUtil.message(this, result.code, result.detail));
                }
                return;
            }
            loadConversations();
            if (announce) {
                if (result.newInbox > 0) {
                    T.showShort(this, getString(R.string.sync_new_mail, result.newInbox));
                } else {
                    T.showShort(this, R.string.sync_up_to_date);
                }
            }
        });
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_search) {
            startActivity(new Intent(this, MySearchableActivity.class));
            return true;
        }
        if (id == R.id.action_add) {
            startActivity(new Intent(this, SendMailActivity.class));
            return true;
        }
        if (id == R.id.action_refresh) {
            sync(true);
            return true;
        }
        if (id == R.id.action_contacts) {
            startActivity(new Intent(this, ContactsActivity.class));
            return true;
        }
        if (id == R.id.action_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}

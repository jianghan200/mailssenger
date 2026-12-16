package com.mailssenger.activity;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.MenuItem;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import com.mailssenger.CommonApplication;
import com.mailssenger.R;
import com.mailssenger.core.Prefs;
import com.mailssenger.data.MailRepository;
import com.mailssenger.util.NetUtil;

/**
 * Shared plumbing for screens: repository access, an offline banner when the
 * layout includes one, and a standard Up button. There is no analytics, update
 * SDK or always-on background service here anymore - those were removed with
 * the dead 2014 services.
 */
public abstract class BaseActivity extends AppCompatActivity {

    protected CommonApplication app;
    protected MailRepository repository;
    protected Prefs prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        app = CommonApplication.getInstance();
        repository = app.getRepository();
        prefs = repository.getPrefs();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateNetworkBanner();
    }

    /** Layouts that include {@code network_status_bar} show it only when offline. */
    protected void updateNetworkBanner() {
        View banner = findViewById(R.id.net_status_bar_top);
        if (banner == null) {
            return;
        }
        boolean connected = NetUtil.isNetConnected(this);
        banner.setVisibility(connected ? View.GONE : View.VISIBLE);
        if (!connected) {
            banner.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
                } catch (Exception ignored) {
                    // Some OEM builds do not expose the settings screen.
                }
            });
        }
    }

    protected void setupBackNavigation() {
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setHomeButtonEnabled(true);
        }
    }

    /** If the account disappeared (logout from another task), go back to login. */
    protected boolean requireLoginOrFinish() {
        if (repository.isLoggedIn()) {
            return true;
        }
        Intent intent = new Intent(this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
        return false;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}

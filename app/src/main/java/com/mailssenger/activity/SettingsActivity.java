package com.mailssenger.activity;

import android.Manifest;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.mailssenger.BuildConfig;
import com.mailssenger.R;
import com.mailssenger.core.NotificationHelper;
import com.mailssenger.core.SyncScheduler;
import com.mailssenger.mail.AccountConfig;
import com.mailssenger.util.DialogUtil;
import com.mailssenger.util.ErrorUtil;
import com.mailssenger.util.T;

/**
 * Account summary, notification/background-sync toggles, and sign-out. This
 * screen replaces the old settings strings that had no activity behind them.
 */
public class SettingsActivity extends BaseActivity {

    private static final int REQUEST_NOTIFICATIONS = 602;
    private SwitchCompat switchNotifications;
    private SwitchCompat switchSound;
    private SwitchCompat switchBackground;
    private SwitchCompat switchAvatars;
    private Button syncNowButton;
    private Button logoutButton;
    private Dialog progressDialog;
    private boolean syncing = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        setupBackNavigation();
        setTitle(R.string.settings_title);

        switchNotifications = findViewById(R.id.switch_notifications);
        switchSound = findViewById(R.id.switch_sound);
        switchBackground = findViewById(R.id.switch_background);
        switchAvatars = findViewById(R.id.switch_avatars);
        syncNowButton = findViewById(R.id.settings_sync_now);
        logoutButton = findViewById(R.id.settings_logout);

        bindAccount();
        bindSwitches();
        syncNowButton.setOnClickListener(v -> syncNow());
        logoutButton.setOnClickListener(v -> confirmLogout());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!requireLoginOrFinish()) {
            return;
        }
    }

    private void bindAccount() {
        AccountConfig account = repository.getAccount();
        if (account == null) {
            return;
        }
        TextView email = findViewById(R.id.settings_email);
        TextView imap = findViewById(R.id.settings_imap);
        TextView smtp = findViewById(R.id.settings_smtp);
        TextView version = findViewById(R.id.settings_version);
        email.setText(account.getEmail());
        imap.setText(getString(R.string.settings_imap_format, account.getImapHost(),
                account.getImapPort(), securityLabel(account.getImapSecurity())));
        smtp.setText(getString(R.string.settings_smtp_format, account.getSmtpHost(),
                account.getSmtpPort(), securityLabel(account.getSmtpSecurity())));
        version.setText(getString(R.string.settings_version_format, BuildConfig.VERSION_NAME));
    }

    private String securityLabel(AccountConfig.Security security) {
        if (security == AccountConfig.Security.STARTTLS) {
            return getString(R.string.login_security_starttls);
        }
        if (security == AccountConfig.Security.NONE) {
            return getString(R.string.login_security_none);
        }
        return getString(R.string.login_security_ssl);
    }

    private void bindSwitches() {
        switchNotifications.setChecked(prefs.isNotificationsEnabled());
        switchSound.setChecked(prefs.isSoundEnabled());
        switchBackground.setChecked(prefs.isBackgroundSyncEnabled());
        switchAvatars.setChecked(prefs.isShowAvatars());

        switchNotifications.setOnCheckedChangeListener((button, checked) -> {
            prefs.setNotificationsEnabled(checked);
            if (!checked) {
                NotificationHelper.cancelNewMail(this);
            } else {
                requestNotificationPermissionIfNeeded();
            }
        });
        switchSound.setOnCheckedChangeListener((button, checked) -> prefs.setSoundEnabled(checked));
        switchBackground.setOnCheckedChangeListener((button, checked) -> {
            prefs.setBackgroundSyncEnabled(checked);
            SyncScheduler.scheduleIfEnabled(this);
        });
        switchAvatars.setOnCheckedChangeListener((button, checked) -> prefs.setShowAvatars(checked));
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_NOTIFICATIONS) {
            return;
        }
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            prefs.setNotificationsEnabled(false);
            if (switchNotifications.isChecked()) {
                switchNotifications.setChecked(false);
            }
            NotificationHelper.showPermissionDeniedDialog(this);
        }
    }

    private void syncNow() {
        if (syncing) {
            return;
        }
        syncing = true;
        syncNowButton.setEnabled(false);
        progressDialog = DialogUtil.getLoadingDialog(this, getString(R.string.sync_checking));
        progressDialog.show();
        repository.syncAsync(false, result -> {
            syncing = false;
            syncNowButton.setEnabled(true);
            DialogUtil.dismissQuietly(progressDialog);
            if (isFinishing()) {
                return;
            }
            if (result.success) {
                if (result.newInbox > 0) {
                    T.showShort(this, getString(R.string.sync_new_mail, result.newInbox));
                } else {
                    T.showShort(this, R.string.sync_up_to_date);
                }
            } else {
                T.showLong(this, getString(R.string.sync_failed) + "\n"
                        + ErrorUtil.message(this, result.code, result.detail));
            }
        });
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings_logout_confirm_title)
                .setMessage(R.string.settings_logout_confirm_text)
                .setPositiveButton(R.string.settings_logout_confirm_positive,
                        (dialog, which) -> logout())
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void logout() {
        progressDialog = DialogUtil.getLoadingDialog(this, getString(R.string.settings_logging_out));
        progressDialog.show();
        repository.logoutAsync(result -> {
            DialogUtil.dismissQuietly(progressDialog);
            if (isFinishing()) {
                return;
            }
            if (result.success) {
                Intent intent = new Intent(this, LoginActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
                finish();
            } else {
                T.showLong(this, getString(R.string.settings_logout_failed) + "\n"
                        + ErrorUtil.message(this, result.code, result.detail));
            }
        });
    }

    @Override
    protected void onDestroy() {
        DialogUtil.dismissQuietly(progressDialog);
        super.onDestroy();
    }
}

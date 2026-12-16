package com.mailssenger.activity;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Patterns;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.ActionBar;

import com.mailssenger.R;
import com.mailssenger.mail.AccountConfig;
import com.mailssenger.mail.ProviderPresets;
import com.mailssenger.util.DialogUtil;
import com.mailssenger.util.ErrorUtil;
import com.mailssenger.util.NetUtil;
import com.mailssenger.util.T;

/**
 * Add an email account. The layout keeps the legacy Mailssenger visual
 * language; the logic now auto-fills IMAP/SMTP presets, exposes manual server
 * settings for any provider, validates input and never contains test accounts.
 */
public class LoginActivity extends BaseActivity {

    private static final AccountConfig.Security[] SECURITIES = {
            AccountConfig.Security.SSL,
            AccountConfig.Security.STARTTLS,
            AccountConfig.Security.NONE
    };

    private EditText etAccount;
    private EditText etPW;
    private EditText etImapHost;
    private EditText etImapPort;
    private EditText etSmtpHost;
    private EditText etSmtpPort;
    private Button btnLogin;
    private ImageButton btnClearAccount;
    private ImageButton btnClearPw;
    private LinearLayout advancedPanel;
    private TextView providerHint;
    private TextView advancedToggle;
    private Spinner spImapSecurity;
    private Spinner spSmtpSecurity;
    private CheckBox cbLocalPart;

    private Dialog progressDialog;
    private boolean loggingIn = false;
    private boolean userToggledAdvanced = false;
    private boolean userWantsAdvanced = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.log_in);
        setTitle(R.string.app_name);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(false);
            actionBar.setHomeButtonEnabled(false);
        }
        initViews();
        setupSecuritySpinners();
        setupListeners();
        etAccount.setText(repository.getAccountEmail());
        updateProvider();
    }

    private void initViews() {
        etAccount = findViewById(R.id.et_log_accout);
        etPW = findViewById(R.id.et_log_psw);
        etImapHost = findViewById(R.id.et_imap_host);
        etImapPort = findViewById(R.id.et_imap_port);
        etSmtpHost = findViewById(R.id.et_smtp_host);
        etSmtpPort = findViewById(R.id.et_smtp_port);
        btnLogin = findViewById(R.id.btn_Log_in);
        btnClearAccount = findViewById(R.id.btn_clear);
        btnClearPw = findViewById(R.id.btn_clear2);
        advancedPanel = findViewById(R.id.login_advanced_panel);
        providerHint = findViewById(R.id.login_provider_hint);
        advancedToggle = findViewById(R.id.login_advanced_toggle);
        spImapSecurity = findViewById(R.id.sp_imap_security);
        spSmtpSecurity = findViewById(R.id.sp_smtp_security);
        cbLocalPart = findViewById(R.id.cb_local_part);
    }

    private void setupSecuritySpinners() {
        String[] labels = new String[]{
                getString(R.string.login_security_ssl),
                getString(R.string.login_security_starttls),
                getString(R.string.login_security_none)
        };
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spImapSecurity.setAdapter(adapter);
        spSmtpSecurity.setAdapter(adapter);
        spImapSecurity.setSelection(0);
        spSmtpSecurity.setSelection(0);
    }

    private void setupListeners() {
        etAccount.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                btnClearAccount.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                updateProvider();
            }
        });
        etPW.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                btnClearPw.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
            }
        });
        btnClearAccount.setOnClickListener(v -> etAccount.setText(""));
        btnClearPw.setOnClickListener(v -> etPW.setText(""));
        advancedToggle.setOnClickListener(v -> {
            userToggledAdvanced = true;
            userWantsAdvanced = advancedPanel.getVisibility() != View.VISIBLE;
            setAdvancedVisible(userWantsAdvanced);
        });
        btnLogin.setOnClickListener(v -> attemptLogin());
    }

    private void updateProvider() {
        String email = etAccount.getText().toString().trim();
        ProviderPresets.Preset preset = ProviderPresets.lookup(email);
        if (preset != null) {
            providerHint.setText(getString(R.string.login_provider_hint_known, preset.providerName));
            fillPreset(preset);
            if (userToggledAdvanced) {
                setAdvancedVisible(userWantsAdvanced);
            } else {
                setAdvancedVisible(false);
            }
        } else {
            boolean hasDomain = email.indexOf('@') > 0 && email.indexOf('@') < email.length() - 1;
            if (email.isEmpty()) {
                providerHint.setText("");
            } else if (hasDomain) {
                providerHint.setText(R.string.login_provider_hint_unknown);
            } else {
                providerHint.setText("");
            }
            if (userToggledAdvanced) {
                setAdvancedVisible(userWantsAdvanced);
            } else {
                setAdvancedVisible(hasDomain);
            }
        }
    }

    private void fillPreset(ProviderPresets.Preset preset) {
        etImapHost.setText(preset.imapHost);
        etImapPort.setText(String.valueOf(preset.imapPort));
        spImapSecurity.setSelection(securityIndex(preset.imapSecurity));
        etSmtpHost.setText(preset.smtpHost);
        etSmtpPort.setText(String.valueOf(preset.smtpPort));
        spSmtpSecurity.setSelection(securityIndex(preset.smtpSecurity));
        cbLocalPart.setChecked(preset.localPartUsernames);
    }

    private void setAdvancedVisible(boolean visible) {
        advancedPanel.setVisibility(visible ? View.VISIBLE : View.GONE);
        advancedToggle.setText(visible
                ? R.string.login_advanced_toggle_hide : R.string.login_advanced_toggle_show);
    }

    private int securityIndex(AccountConfig.Security security) {
        for (int i = 0; i < SECURITIES.length; i++) {
            if (SECURITIES[i] == security) {
                return i;
            }
        }
        return 0;
    }

    private AccountConfig.Security selectedSecurity(Spinner spinner) {
        int position = spinner.getSelectedItemPosition();
        if (position < 0 || position >= SECURITIES.length) {
            return AccountConfig.Security.SSL;
        }
        return SECURITIES[position];
    }

    private void attemptLogin() {
        if (loggingIn) {
            return;
        }
        String email = etAccount.getText().toString().trim();
        String password = etPW.getText().toString();
        if (email.isEmpty() || password.isEmpty()) {
            T.showLong(this, R.string.error_login_missing);
            return;
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            T.showLong(this, R.string.error_login_invalid_email);
            return;
        }
        String imapHost = etImapHost.getText().toString().trim();
        String smtpHost = etSmtpHost.getText().toString().trim();
        if (imapHost.isEmpty() || smtpHost.isEmpty()) {
            setAdvancedVisible(true);
            T.showLong(this, R.string.error_login_missing_server);
            return;
        }
        int imapPort = parsePort(etImapPort.getText().toString());
        int smtpPort = parsePort(etSmtpPort.getText().toString());
        if (imapPort <= 0 || smtpPort <= 0) {
            setAdvancedVisible(true);
            T.showLong(this, R.string.error_login_port);
            return;
        }
        if (!NetUtil.isNetConnected(this)) {
            T.showLong(this, R.string.net_error_tip);
            return;
        }

        AccountConfig config = new AccountConfig();
        config.setEmail(email);
        config.setPassword(password);
        config.setImapHost(imapHost);
        config.setImapPort(imapPort);
        config.setImapSecurity(selectedSecurity(spImapSecurity));
        config.setSmtpHost(smtpHost);
        config.setSmtpPort(smtpPort);
        config.setSmtpSecurity(selectedSecurity(spSmtpSecurity));
        config.setLocalPartUsernames(cbLocalPart.isChecked());

        hideKeyboard();
        loggingIn = true;
        btnLogin.setEnabled(false);
        progressDialog = DialogUtil.getLoadingDialog(this, getString(R.string.login_connecting));
        progressDialog.show();

        repository.loginAsync(config, result -> {
            DialogUtil.dismissQuietly(progressDialog);
            loggingIn = false;
            btnLogin.setEnabled(true);
            if (isFinishing()) {
                return;
            }
            if (result.success) {
                T.showLong(this, R.string.login_success);
                Intent intent = new Intent(this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
                finish();
            } else {
                new AlertDialog.Builder(this)
                        .setTitle(R.string.error_dialog_title)
                        .setMessage(ErrorUtil.message(this, result.code, result.detail))
                        .setPositiveButton(R.string.action_ok, null)
                        .show();
            }
        });
    }

    private static int parsePort(String text) {
        if (text == null || text.trim().isEmpty()) {
            return -1;
        }
        try {
            int port = Integer.parseInt(text.trim());
            return port > 0 && port < 65536 ? port : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            View focus = getCurrentFocus();
            if (focus != null) {
                imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            }
        }
    }

    @Override
    protected void onDestroy() {
        DialogUtil.dismissQuietly(progressDialog);
        super.onDestroy();
    }
}

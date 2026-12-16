package com.mailssenger.activity;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.format.Formatter;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.ActionBar;
import androidx.core.text.HtmlCompat;

import com.mailssenger.R;
import com.mailssenger.mail.MailParser;
import com.mailssenger.mail.OutgoingMail;
import com.mailssenger.model.ComposeMode;
import com.mailssenger.model.MailModel;
import com.mailssenger.util.Async;
import com.mailssenger.util.DialogUtil;
import com.mailssenger.util.ErrorUtil;
import com.mailssenger.util.T;
import com.mailssenger.util.TimeUtil;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.mail.Address;
import javax.mail.internet.AddressException;
import javax.mail.internet.InternetAddress;

/**
 * Compose screen for new mail, reply, reply-all and forward. Attachments are
 * picked with the Storage Access Framework, read off the main thread and sent
 * as real MIME parts; a successful send is cached locally as outgoing mail.
 */
public class SendMailActivity extends BaseActivity {

    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_MAIL_ID = "mail_id";
    public static final String EXTRA_PREFILL_TO = "prefill_to";

    private static final long MAX_ATTACHMENT_BYTES = 15L * 1024 * 1024;

    private EditText toEt;
    private EditText ccEt;
    private EditText bccEt;
    private EditText subjectEt;
    private EditText bodyEt;
    private Button sendBtn;
    private TextView attachmentsTv;
    private final List<PendingAttachment> attachments = new ArrayList<>();
    private ActivityResultLauncher<String[]> filePicker;
    private int mode = ComposeMode.NEW;
    private String sourceMailId;
    private boolean sending = false;
    private Dialog progressDialog;

    public static void start(Context context, int mode, String sourceMailId) {
        Intent intent = new Intent(context, SendMailActivity.class);
        intent.putExtra(EXTRA_MODE, mode);
        intent.putExtra(EXTRA_MAIL_ID, sourceMailId);
        context.startActivity(intent);
    }

    public static void startNewTo(Context context, String to) {
        Intent intent = new Intent(context, SendMailActivity.class);
        intent.putExtra(EXTRA_MODE, ComposeMode.NEW);
        intent.putExtra(EXTRA_PREFILL_TO, to);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        filePicker = registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(),
                this::onFilesPicked);
        setContentView(R.layout.send_mail);
        setupBackNavigation();
        mode = getIntent().getIntExtra(EXTRA_MODE, ComposeMode.NEW);
        sourceMailId = getIntent().getStringExtra(EXTRA_MAIL_ID);

        bindViews();
        sendBtn.setOnClickListener(v -> sendMail());
        findViewById(R.id.buttonAttachment).setOnClickListener(v -> openFilePicker());

        if (mode == ComposeMode.NEW) {
            setTitle(R.string.compose_title_new);
            String prefillTo = getIntent().getStringExtra(EXTRA_PREFILL_TO);
            if (prefillTo != null && !prefillTo.trim().isEmpty()) {
                toEt.setText(prefillTo.trim());
            }
        } else {
            MailModel source = sourceMailId == null ? null : repository.getMail(sourceMailId);
            if (source == null) {
                T.showShort(this, R.string.mail_not_found);
                finish();
                return;
            }
            int titleRes = mode == ComposeMode.FORWARD ? R.string.compose_title_forward
                    : (mode == ComposeMode.REPLY_ALL ? R.string.compose_title_reply_all
                    : R.string.compose_title_reply);
            setTitle(titleRes);
            prefillFrom(source);
        }
    }

    private void bindViews() {
        toEt = findViewById(R.id.editTextTo);
        ccEt = findViewById(R.id.editTextCcWho);
        bccEt = findViewById(R.id.editTextBccWho);
        subjectEt = findViewById(R.id.editTextSubject);
        bodyEt = findViewById(R.id.editTextMessage);
        sendBtn = findViewById(R.id.buttonSend);
        attachmentsTv = findViewById(R.id.textAttachments);
    }

    private void prefillFrom(MailModel source) {
        String self = repository.getAccountEmail();
        Address[] from = MailParser.parseAddresses(source.getFromWho());
        Address[] to = MailParser.parseAddresses(source.getToWho());
        Address[] cc = MailParser.parseAddresses(source.getCcWho());

        Address[] replyTo = MailParser.parseAddresses(source.getReplyTo());
        String replyTarget = "";
        if (source.isOutgoing()) {
            replyTarget = MailParser.firstNonSelfAddress(to, self);
            if (replyTarget.isEmpty()) {
                replyTarget = MailParser.firstNonSelfAddress(cc, self);
            }
        } else {
            // RFC 5322 Reply-To overrides From for replies. Reply-all includes
            // both the Reply-To target and the original From/Cc participants.
            replyTarget = MailParser.firstNonSelfAddress(replyTo, self);
            if (replyTarget.isEmpty()) {
                replyTarget = MailParser.firstNonSelfAddress(from, self);
            }
        }
        if (replyTarget.isEmpty()) {
            replyTarget = source.getPeerEmail();
        }

        if (mode != ComposeMode.FORWARD) {
            if (!replyTarget.isEmpty()) {
                toEt.setText(replyTarget);
            }
            if (mode == ComposeMode.REPLY_ALL) {
                Set<String> ccSet = new LinkedHashSet<>();
                addRecipients(ccSet, from, self, replyTarget);
                addRecipients(ccSet, to, self, replyTarget);
                addRecipients(ccSet, cc, self, replyTarget);
                if (!ccSet.isEmpty()) {
                    ccEt.setText(joinAddresses(ccSet));
                }
            }
        }

        String subject = source.getSubject().trim();
        if (mode == ComposeMode.FORWARD) {
            subjectEt.setText(withSubjectPrefix(subject, "Fwd:"));
        } else {
            subjectEt.setText(withSubjectPrefix(subject, "Re:"));
        }

        String plainBody = plainBody(source);
        if (mode == ComposeMode.FORWARD) {
            String header = getString(R.string.compose_forward_header,
                    source.getFromWho(), TimeUtil.quoteDate(source.getTime()),
                    subject.isEmpty() ? getString(R.string.mail_no_subject) : subject,
                    source.getToWho());
            bodyEt.setText(header + plainBody);
        } else {
            String intro = getString(R.string.compose_quote_intro,
                    TimeUtil.quoteDate(source.getTime()), source.getFromWho());
            bodyEt.setText(intro + "\n" + quote(plainBody));
        }
        bodyEt.setSelection(0);
    }

    private static String plainBody(MailModel mail) {
        String plain = mail.getContent();
        if (plain != null && !plain.trim().isEmpty()) {
            return plain;
        }
        String html = mail.getHtml();
        if (html != null && !html.trim().isEmpty()) {
            return HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY).toString();
        }
        return "";
    }

    private static String quote(String text) {
        if (text == null || text.isEmpty()) {
            return "> ";
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder builder = new StringBuilder();
        for (String line : normalized.split("\n", -1)) {
            builder.append("> ").append(line).append('\n');
        }
        return builder.toString();
    }

    private static String withSubjectPrefix(String subject, String prefix) {
        if (subject.regionMatches(true, 0, prefix, 0, prefix.length())) {
            return subject;
        }
        if ("Fwd:".equals(prefix) && subject.regionMatches(true, 0, "Fw:", 0, 3)) {
            return subject;
        }
        return subject.isEmpty() ? prefix : prefix + " " + subject;
    }

    private static void addRecipients(Set<String> target, Address[] addresses,
                                      String self, String exclude) {
        if (addresses == null) {
            return;
        }
        for (Address address : addresses) {
            String email = MailParser.addressOnly(address);
            if (email.isEmpty() || email.equalsIgnoreCase(self) || email.equalsIgnoreCase(exclude)) {
                continue;
            }
            target.add(email.toLowerCase(Locale.ROOT));
        }
    }

    private static String joinAddresses(Set<String> addresses) {
        StringBuilder builder = new StringBuilder();
        for (String address : addresses) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(address);
        }
        return builder.toString();
    }

    // ---------------------------------------------------------------------
    // Attachments
    // ---------------------------------------------------------------------

    private void openFilePicker() {
        try {
            filePicker.launch(new String[]{"*/*"});
        } catch (ActivityNotFoundException e) {
            T.showLong(this, R.string.compose_attachment_failed);
        } catch (Exception e) {
            T.showLong(this, R.string.compose_attachment_failed);
        }
    }

    private void onFilesPicked(List<Uri> uris) {
        if (uris == null || uris.isEmpty()) {
            return;
        }
        long knownTotal = 0;
        for (PendingAttachment existing : attachments) {
            if (existing.size > 0) {
                knownTotal += existing.size;
            }
        }
        for (Uri uri : uris) {
            PendingAttachment pending = describeUri(uri);
            if (pending == null) {
                T.showLong(this, R.string.compose_attachment_failed);
                continue;
            }
            if (pending.size > 0 && knownTotal + pending.size > MAX_ATTACHMENT_BYTES) {
                T.showLong(this, R.string.compose_attachment_too_large);
                continue;
            }
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
                // Some providers do not offer persistable grants; the URI still
                // remains readable for the current process until it is sent.
            }
            if (pending.size > 0) {
                knownTotal += pending.size;
            }
            attachments.add(pending);
        }
        updateAttachmentsLabel();
    }

    private PendingAttachment describeUri(Uri uri) {
        if (uri == null) {
            return null;
        }
        String name = null;
        long size = -1;
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIndex >= 0) {
                    name = cursor.getString(nameIndex);
                }
                int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex);
                }
            }
        } catch (Exception ignored) {
            // Provider may not answer metadata queries; fall back to the URI.
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {
                }
            }
        }
        if (name == null || name.trim().isEmpty()) {
            name = uri.getLastPathSegment();
        }
        if (name == null || name.trim().isEmpty()) {
            name = "attachment";
        }
        String mime = null;
        try {
            mime = getContentResolver().getType(uri);
        } catch (Exception ignored) {
        }
        if (mime == null || mime.trim().isEmpty()) {
            mime = "application/octet-stream";
        }
        PendingAttachment pending = new PendingAttachment();
        pending.uri = uri;
        pending.name = name.trim();
        pending.mime = mime;
        pending.size = size;
        return pending;
    }

    private void updateAttachmentsLabel() {
        if (attachments.isEmpty()) {
            attachmentsTv.setVisibility(View.GONE);
            return;
        }
        StringBuilder builder = new StringBuilder(getString(R.string.compose_attachments_label));
        for (PendingAttachment pending : attachments) {
            builder.append('\n').append(pending.name);
            if (pending.size > 0) {
                builder.append("  (").append(Formatter.formatFileSize(this, pending.size)).append(')');
            }
        }
        attachmentsTv.setText(builder.toString());
        attachmentsTv.setVisibility(View.VISIBLE);
    }

    // ---------------------------------------------------------------------
    // Sending
    // ---------------------------------------------------------------------

    private void sendMail() {
        if (sending) {
            return;
        }
        final String to = normalizeAddressInput(toEt.getText().toString());
        final String cc = normalizeAddressInput(ccEt.getText().toString());
        final String bcc = normalizeAddressInput(bccEt.getText().toString());
        if (to.isEmpty()) {
            T.showShort(this, R.string.compose_to_required);
            return;
        }
        if (!isValidAddressList(to) || !isValidAddressList(cc) || !isValidAddressList(bcc)) {
            T.showShort(this, R.string.compose_invalid_address);
            return;
        }
        if (!requireLoginOrFinish()) {
            return;
        }

        final OutgoingMail mail = new OutgoingMail();
        mail.to = to;
        mail.cc = cc;
        mail.bcc = bcc;
        mail.subject = subjectEt.getText().toString().trim();
        mail.body = bodyEt.getText().toString();

        if (mode == ComposeMode.REPLY || mode == ComposeMode.REPLY_ALL) {
            MailModel source = sourceMailId == null ? null : repository.getMail(sourceMailId);
            if (source != null && !source.getMessageId().isEmpty()) {
                mail.inReplyTo = source.getMessageId();
                mail.references = MailParser.buildReferences(source.getReferences(),
                        source.getMessageId());
            }
        }

        hideKeyboard();
        sending = true;
        sendBtn.setEnabled(false);
        progressDialog = DialogUtil.getLoadingDialog(this, getString(R.string.compose_sending));
        progressDialog.show();

        final List<PendingAttachment> toRead = new ArrayList<>(attachments);
        Async.run(() -> {
            List<OutgoingMail.Attachment> loaded = new ArrayList<>();
            long total = 0;
            String error = null;
            for (PendingAttachment pending : toRead) {
                try {
                    byte[] data = readUri(pending.uri, MAX_ATTACHMENT_BYTES);
                    total += data.length;
                    if (total > MAX_ATTACHMENT_BYTES) {
                        error = getString(R.string.compose_attachment_too_large);
                        break;
                    }
                    loaded.add(new OutgoingMail.Attachment(pending.name, pending.mime, data));
                } catch (AttachmentTooLargeException e) {
                    error = getString(R.string.compose_attachment_too_large);
                    break;
                } catch (Exception e) {
                    error = getString(R.string.compose_attachment_failed);
                    break;
                }
            }
            final String readError = error;
            if (readError != null) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    DialogUtil.dismissQuietly(progressDialog);
                    sending = false;
                    sendBtn.setEnabled(true);
                    T.showLong(this, readError);
                });
                return;
            }
            mail.attachments.addAll(loaded);
            repository.sendAsync(mail, result -> {
                DialogUtil.dismissQuietly(progressDialog);
                sending = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (result.success) {
                    T.showShort(this, result.serverSaved
                            ? R.string.compose_sent : R.string.compose_sent_not_saved);
                    finish();
                } else {
                    sendBtn.setEnabled(true);
                    T.showLong(this, getString(R.string.compose_send_failed) + "\n"
                            + ErrorUtil.message(this, result.code, result.detail));
                }
            });
        });
    }

    private byte[] readUri(Uri uri, long maxBytes) throws Exception {
        InputStream in = null;
        try {
            in = getContentResolver().openInputStream(uri);
            if (in == null) {
                throw new IOException("Unable to open selected file");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            long total = 0;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new AttachmentTooLargeException();
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static String normalizeAddressInput(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace(';', ',').trim();
    }

    private static boolean isValidAddressList(String header) {
        if (header == null || header.trim().isEmpty()) {
            return true;
        }
        try {
            Address[] addresses = InternetAddress.parse(header, true);
            if (addresses == null || addresses.length == 0) {
                return false;
            }
            for (Address address : addresses) {
                String email = MailParser.addressOnly(address);
                if (email.isEmpty() || email.indexOf('@') <= 0 || email.indexOf('@') == email.length() - 1) {
                    return false;
                }
            }
            return true;
        } catch (AddressException e) {
            return false;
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

    private static final class PendingAttachment {
        Uri uri;
        String name;
        String mime;
        long size;
    }

    private static final class AttachmentTooLargeException extends Exception {
        AttachmentTooLargeException() {
            super("Attachment is too large");
        }
    }
}

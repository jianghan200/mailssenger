package com.mailssenger.activity;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.format.Formatter;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.text.HtmlCompat;

import com.mailssenger.R;
import com.mailssenger.model.AttachmentInfo;
import com.mailssenger.model.ComposeMode;
import com.mailssenger.model.MailModel;
import com.mailssenger.util.DialogUtil;
import com.mailssenger.util.ErrorUtil;
import com.mailssenger.util.T;
import com.mailssenger.util.TimeUtil;

import java.io.File;

/**
 * Full message view: safely rendered body (TextView + HtmlCompat, no WebView or
 * JavaScript), recipients, on-demand attachments and reply/reply-all/forward,
 * read/unread and delete actions.
 */
public class MailContentActivity extends BaseActivity {

    public static final String EXTRA_MAIL_ID = "mail_id";

    private MailModel mail;
    private Dialog progressDialog;

    public static void start(Context context, String mailId) {
        Intent intent = new Intent(context, MailContentActivity.class);
        intent.putExtra(EXTRA_MAIL_ID, mailId);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.info_content);
        setupBackNavigation();
        setTitle(R.string.mail_screen_title);

        String mailId = getIntent().getStringExtra(EXTRA_MAIL_ID);
        mail = mailId == null ? null : repository.getMail(mailId);
        if (mail == null) {
            T.showShort(this, R.string.mail_not_found);
            finish();
            return;
        }
        if (!mail.isOutgoing() && !mail.isSeen()) {
            repository.markSeen(mail.getId(), true);
            mail.setSeen(true);
        }
        render();
    }

    private void render() {
        TextView title = findViewById(R.id.info_content_title);
        TextView from = findViewById(R.id.info_content_from);
        TextView time = findViewById(R.id.info_content_time);
        TextView recipients = findViewById(R.id.info_content_recipients);
        TextView localNote = findViewById(R.id.info_content_local_note);
        TextView content = findViewById(R.id.info_content_main_text);
        LinearLayout attachmentsContainer = findViewById(R.id.info_content_attachments_container);
        LinearLayout attachmentsList = findViewById(R.id.info_content_attachments);

        String subject = mail.getSubject().trim();
        title.setText(subject.isEmpty() ? getString(R.string.mail_no_subject) : subject);
        from.setText(getString(R.string.mail_from_format, mail.getFromWho()));
        time.setText(TimeUtil.fullTime(mail.getTime()));

        StringBuilder recipientText = new StringBuilder();
        if (!mail.getToWho().trim().isEmpty()) {
            recipientText.append(getString(R.string.mail_to_format, mail.getToWho()));
        }
        if (!mail.getCcWho().trim().isEmpty()) {
            if (recipientText.length() > 0) {
                recipientText.append('\n');
            }
            recipientText.append(getString(R.string.mail_cc_format, mail.getCcWho()));
        }
        if (!mail.getBccWho().trim().isEmpty()) {
            if (recipientText.length() > 0) {
                recipientText.append('\n');
            }
            recipientText.append(getString(R.string.mail_bcc_format, mail.getBccWho()));
        }
        if (recipientText.length() == 0) {
            recipients.setVisibility(View.GONE);
        } else {
            recipients.setVisibility(View.VISIBLE);
            recipients.setText(recipientText);
        }

        if (mail.isOutgoing() && !mail.isServerSaved()) {
            localNote.setVisibility(View.VISIBLE);
        } else {
            localNote.setVisibility(View.GONE);
        }

        String bodyText = mail.getContent();
        if (bodyText.trim().isEmpty() && !mail.getHtml().trim().isEmpty()) {
            setSafeHtml(content, HtmlCompat.fromHtml(mail.getHtml(),
                    HtmlCompat.FROM_HTML_MODE_LEGACY));
        } else if (bodyText.trim().isEmpty()) {
            content.setText(R.string.mail_no_content);
        } else {
            content.setText(bodyText);
        }

        attachmentsList.removeAllViews();
        if (mail.getAttachments().isEmpty()) {
            attachmentsContainer.setVisibility(View.GONE);
        } else {
            attachmentsContainer.setVisibility(View.VISIBLE);
            int padding = (int) (8 * getResources().getDisplayMetrics().density);
            for (final AttachmentInfo info : mail.getAttachments()) {
                TextView row = new TextView(this);
                String label = info.name;
                if (info.size > 0) {
                    label = label + "  (" + Formatter.formatFileSize(this, info.size) + ")";
                }
                row.setText(label);
                row.setTextColor(ContextCompat.getColor(this, R.color.app_main_color_shadow));
                row.setTextSize(15f);
                row.setPadding(0, padding, 0, padding);
                row.setClickable(true);
                row.setOnClickListener(v -> openAttachment(info));
                attachmentsList.addView(row);
            }
        }
    }

    /**
     * Replaces HtmlCompat's URLSpans with spans that ask before leaving the
     * app. This keeps message content from launching arbitrary external apps
     * or URLs on a single accidental tap.
     */
    private void setSafeHtml(TextView view, CharSequence html) {
        if (!(html instanceof Spanned)) {
            view.setText(html);
            return;
        }
        SpannableStringBuilder builder = new SpannableStringBuilder(html);
        URLSpan[] spans = builder.getSpans(0, builder.length(), URLSpan.class);
        for (URLSpan span : spans) {
            int start = builder.getSpanStart(span);
            int end = builder.getSpanEnd(span);
            int flags = builder.getSpanFlags(span);
            if (start < 0 || end <= start) {
                continue;
            }
            builder.removeSpan(span);
            builder.setSpan(new ConfirmUrlSpan(span.getURL()), start, end, flags);
        }
        view.setText(builder);
        view.setMovementMethod(LinkMovementMethod.getInstance());
    }

    private final class ConfirmUrlSpan extends URLSpan {
        ConfirmUrlSpan(String url) {
            super(url);
        }

        @Override
        public void onClick(View widget) {
            final String url = getURL();
            new AlertDialog.Builder(MailContentActivity.this)
                    .setTitle(R.string.mail_open_link_title)
                    .setMessage(url)
                    .setPositiveButton(R.string.mail_open_link_positive,
                            (dialog, which) -> openExternalLink(url))
                    .setNegativeButton(R.string.action_cancel, null)
                    .show();
        }
    }

    private void openExternalLink(String url) {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(view);
        } catch (ActivityNotFoundException e) {
            T.showShort(this, R.string.mail_no_browser);
        } catch (Exception e) {
            T.showShort(this, R.string.mail_no_browser);
        }
    }

    private void openAttachment(final AttachmentInfo info) {
        T.showShort(this, R.string.mail_attachment_downloading);
        repository.fetchAttachmentAsync(mail.getId(), info.index, result -> {
            if (isFinishing()) {
                return;
            }
            if (!result.success) {
                T.showLong(this, getString(R.string.mail_attachment_open_failed) + "\n"
                        + ErrorUtil.message(this, result.code, result.detail));
                return;
            }
            openFile(result.file, result.mimeType, result.name);
        });
    }

    private void openFile(File file, String mimeType, String name) {
        if (file == null || !file.exists()) {
            T.showShort(this, R.string.mail_attachment_open_failed);
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            String mime = mimeType == null || mimeType.trim().isEmpty()
                    ? "application/octet-stream" : mimeType.trim();
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, mime);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(view, getString(R.string.mail_attachment_chooser)));
        } catch (ActivityNotFoundException e) {
            T.showShort(this, R.string.mail_attachment_no_app);
        } catch (Exception e) {
            T.showShort(this, R.string.mail_attachment_open_failed);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.mail_content, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        super.onPrepareOptionsMenu(menu);
        MenuItem toggle = menu.findItem(R.id.action_toggle_unread);
        if (toggle != null && mail != null) {
            toggle.setVisible(!mail.isOutgoing());
            toggle.setTitle(mail.isSeen() ? R.string.mail_mark_unread : R.string.mail_mark_read);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_reply) {
            SendMailActivity.start(this, ComposeMode.REPLY, mail.getId());
            return true;
        }
        if (id == R.id.action_reply_all) {
            SendMailActivity.start(this, ComposeMode.REPLY_ALL, mail.getId());
            return true;
        }
        if (id == R.id.action_forward) {
            SendMailActivity.start(this, ComposeMode.FORWARD, mail.getId());
            return true;
        }
        if (id == R.id.action_toggle_unread) {
            if (!mail.isOutgoing()) {
                boolean seen = !mail.isSeen();
                repository.markSeen(mail.getId(), seen);
                mail.setSeen(seen);
                invalidateOptionsMenu();
            }
            return true;
        }
        if (id == R.id.action_delete) {
            confirmDelete();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setMessage(R.string.delete_mail_confirm)
                .setPositiveButton(R.string.action_delete, (dialog, which) -> {
                    progressDialog = DialogUtil.getLoadingDialog(this, getString(R.string.action_delete) + "…");
                    progressDialog.show();
                    repository.deleteAsync(mail.getId(), result -> {
                        DialogUtil.dismissQuietly(progressDialog);
                        if (isFinishing()) {
                            return;
                        }
                        if (result.success) {
                            T.showShort(this, R.string.delete_mail_success);
                            finish();
                        } else {
                            T.showLong(this, getString(R.string.delete_mail_failed) + "\n"
                                    + ErrorUtil.message(this, result.code, result.detail));
                        }
                    });
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    @Override
    protected void onDestroy() {
        DialogUtil.dismissQuietly(progressDialog);
        super.onDestroy();
    }
}

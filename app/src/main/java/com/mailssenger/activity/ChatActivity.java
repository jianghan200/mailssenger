package com.mailssenger.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;

import com.mailssenger.R;
import com.mailssenger.adapter.MessageAdapter;
import com.mailssenger.mail.MailParser;
import com.mailssenger.mail.OutgoingMail;
import com.mailssenger.model.ContactModel;
import com.mailssenger.model.MailModel;
import com.mailssenger.util.ErrorUtil;
import com.mailssenger.util.T;
import com.mailssenger.xlistview.MsgListView;
import com.mailssenger.xlistview.MsgListView.IXListViewListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A chat-style thread with one contact. Every bubble is a real email: quick
 * messages are sent as replies through SMTP and stored in the Sent folder, so
 * no proprietary chat server is required.
 */
public class ChatActivity extends BaseActivity implements IXListViewListener {

    public static final String EXTRA_PEER_EMAIL = "peer_email";
    public static final String EXTRA_PEER_NAME = "peer_name";

    private String peerEmail;
    private String peerName;
    private MsgListView msgListView;
    private MessageAdapter adapter;
    private EditText msgEt;
    private Button sendBtn;
    private TextView emptyView;
    private boolean sending = false;

    public static void start(Context context, String peerEmail, String peerName) {
        Intent intent = new Intent(context, ChatActivity.class);
        intent.putExtra(EXTRA_PEER_EMAIL, peerEmail);
        intent.putExtra(EXTRA_PEER_NAME, peerName);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.chat_main);
        peerEmail = getIntent().getStringExtra(EXTRA_PEER_EMAIL);
        peerName = getIntent().getStringExtra(EXTRA_PEER_NAME);
        if (peerEmail == null || peerEmail.trim().isEmpty()) {
            finish();
            return;
        }
        peerEmail = peerEmail.trim().toLowerCase(Locale.ROOT);
        setupBackNavigation();

        msgListView = findViewById(R.id.msg_listView);
        msgListView.setPullLoadEnable(false);
        msgListView.setXListViewListener(this);
        adapter = new MessageAdapter(this, new ArrayList<>(), peerEmail);
        msgListView.setAdapter(adapter);
        emptyView = findViewById(R.id.chat_empty);
        msgEt = findViewById(R.id.msg_et);
        sendBtn = findViewById(R.id.send_btn);
        ImageButton mailBtn = findViewById(R.id.face_btn);

        msgEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateSendEnabled();
            }
        });
        sendBtn.setOnClickListener(v -> sendQuickMessage());
        mailBtn.setOnClickListener(v -> SendMailActivity.startNewTo(this, peerEmail));
        updateSendEnabled();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (peerEmail == null) {
            return;
        }
        if (!requireLoginOrFinish()) {
            return;
        }
        updateTitle();
        repository.markThreadSeen(peerEmail);
        loadThread();
    }

    private void updateTitle() {
        ContactModel contact = repository.getContact(peerEmail);
        String name;
        if (contact != null) {
            name = contact.getDisplayName();
        } else if (peerName != null && !peerName.trim().isEmpty()) {
            name = peerName.trim();
        } else {
            name = peerEmail;
        }
        setTitle(name);
    }

    private void loadThread() {
        List<MailModel> list = repository.getThread(peerEmail);
        adapter.setMails(list);
        emptyView.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        if (!list.isEmpty()) {
            msgListView.post(() -> {
                if (!isFinishing() && adapter.getCount() > 0) {
                    msgListView.setSelection(adapter.getCount() - 1);
                }
            });
        }
    }

    private void updateSendEnabled() {
        boolean hasText = msgEt != null && !msgEt.getText().toString().trim().isEmpty();
        sendBtn.setEnabled(!sending && hasText);
    }

    private void sendQuickMessage() {
        if (sending) {
            return;
        }
        final String text = msgEt.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        hidingKeyboard();
        sending = true;
        updateSendEnabled();

        List<MailModel> current = repository.getThread(peerEmail);
        MailModel last = current.isEmpty() ? null : current.get(current.size() - 1);
        OutgoingMail mail = new OutgoingMail();
        mail.to = peerEmail;
        mail.body = text;
        if (last == null) {
            mail.subject = getString(R.string.chat_default_subject);
        } else {
            String previousSubject = last.getSubject().trim();
            if (previousSubject.isEmpty()) {
                previousSubject = getString(R.string.chat_default_subject);
            }
            mail.subject = withReplyPrefix(previousSubject);
            if (!last.getMessageId().isEmpty()) {
                mail.inReplyTo = last.getMessageId();
                mail.references = MailParser.buildReferences(last.getReferences(), last.getMessageId());
            }
        }

        repository.sendAsync(mail, result -> {
            sending = false;
            if (isFinishing()) {
                return;
            }
            if (result.success) {
                msgEt.setText("");
                loadThread();
            } else {
                updateSendEnabled();
                T.showLong(this, getString(R.string.compose_send_failed) + "\n"
                        + ErrorUtil.message(this, result.code, result.detail));
            }
        });
    }

    private static String withReplyPrefix(String subject) {
        if (subject.regionMatches(true, 0, "Re:", 0, 3)) {
            return subject;
        }
        return "Re: " + subject;
    }

    private void hidingKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(msgEt.getWindowToken(), 0);
        }
    }

    @Override
    public void onRefresh() {
        repository.syncAsync(false, result -> {
            msgListView.stopRefresh();
            if (isFinishing()) {
                return;
            }
            if (!result.success) {
                T.showLong(this, getString(R.string.sync_failed) + "\n"
                        + ErrorUtil.message(this, result.code, result.detail));
            }
            repository.markThreadSeen(peerEmail);
            loadThread();
        });
    }

    @Override
    public void onLoadMore() {
        msgListView.stopLoadMore();
    }
}

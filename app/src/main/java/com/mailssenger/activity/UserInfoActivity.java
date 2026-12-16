package com.mailssenger.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.ImageView;
import android.widget.TextView;

import com.mailssenger.R;
import com.mailssenger.model.ContactModel;
import com.mailssenger.util.AvatarUtil;

import java.util.Locale;

/** Simple contact profile reached by tapping an incoming avatar in a chat. */
public class UserInfoActivity extends BaseActivity {

    public static final String EXTRA_EMAIL = "email";

    public static void start(Context context, String email) {
        Intent intent = new Intent(context, UserInfoActivity.class);
        intent.putExtra(EXTRA_EMAIL, email);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.user_info);
        setupBackNavigation();
        setTitle(R.string.user_info_title);

        String email = getIntent().getStringExtra(EXTRA_EMAIL);
        if (email == null || email.trim().isEmpty()) {
            finish();
            return;
        }
        email = email.trim().toLowerCase(Locale.ROOT);
        ContactModel contact = repository.getContact(email);
        final String displayName = contact != null ? contact.getDisplayName() : email;

        ImageView avatar = findViewById(R.id.user_info_avatar);
        avatar.setImageResource(AvatarUtil.avatarFor(email));
        ((TextView) findViewById(R.id.user_info_name)).setText(displayName);
        ((TextView) findViewById(R.id.user_info_email)).setText(email);
        final String finalEmail = email;
        findViewById(R.id.user_info_chat).setOnClickListener(
                v -> ChatActivity.start(this, finalEmail, displayName));
    }
}

package com.mailssenger.util;

import android.app.Activity;
import android.text.InputType;
import android.util.Patterns;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;

import com.mailssenger.R;
import com.mailssenger.data.MailRepository;

/** Shared "Add contact" dialog used by the contacts screen. */
public final class ContactDialog {

    private ContactDialog() {
    }

    public static void show(Activity activity, MailRepository repository, Runnable onSaved) {
        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (20 * activity.getResources().getDisplayMetrics().density);
        container.setPadding(padding, padding / 2, padding, 0);

        EditText name = new EditText(activity);
        name.setHint(R.string.add_contact_name_hint);
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        container.addView(name, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        EditText email = new EditText(activity);
        email.setHint(R.string.add_contact_email_hint);
        email.setSingleLine(true);
        email.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        container.addView(email, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.add_contact_title)
                .setView(container)
                .setPositiveButton(R.string.action_save, null)
                .setNegativeButton(R.string.action_cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String emailText = email.getText().toString().trim();
                    if (!Patterns.EMAIL_ADDRESS.matcher(emailText).matches()) {
                        T.showShort(activity, R.string.add_contact_invalid);
                        return;
                    }
                    if (repository.addContact(name.getText().toString(), emailText)) {
                        dialog.dismiss();
                        T.showShort(activity, R.string.add_contact_success);
                        if (onSaved != null) {
                            onSaved.run();
                        }
                    }
                }));
        dialog.show();
    }
}

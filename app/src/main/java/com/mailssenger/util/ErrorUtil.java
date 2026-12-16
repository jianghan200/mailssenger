package com.mailssenger.util;

import android.content.Context;

import com.mailssenger.R;
import com.mailssenger.data.MailRepository;

/** Maps repository error codes to localized, user-readable messages. */
public final class ErrorUtil {

    private ErrorUtil() {
    }

    public static String message(Context context, String code, String detail) {
        if (MailRepository.ERR_AUTH.equals(code)) {
            return context.getString(R.string.error_auth);
        }
        if (MailRepository.ERR_NETWORK.equals(code)) {
            return context.getString(R.string.error_network);
        }
        if (MailRepository.ERR_CONFIG.equals(code)) {
            return context.getString(R.string.error_config);
        }
        if (MailRepository.ERR_STALE.equals(code)) {
            return context.getString(R.string.error_stale);
        }
        if (MailRepository.ERR_SESSION.equals(code)) {
            return context.getString(R.string.error_session);
        }
        String clean = detail == null ? "" : detail.trim();
        if (!clean.isEmpty()) {
            return context.getString(R.string.error_unknown, clean);
        }
        return context.getString(R.string.error_unknown_empty);
    }
}

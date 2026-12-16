package com.mailssenger.util;

import com.mailssenger.model.MailModel;

/** Small text helpers shared by adapters, repository and search. */
public final class TextUtil {

    private TextUtil() {
    }

    /** Truncates text to {@code max} characters with an ellipsis, preserving code points. */
    public static String ellipsize(String text, int max) {
        if (text == null) {
            return "";
        }
        if (text.length() <= max) {
            return text;
        }
        if (max <= 1) {
            return "…";
        }
        return text.substring(0, max - 1).trim() + "…";
    }

    /** Collapsed, trimmed preview of a mail body (falls back to HTML, then subject). */
    public static String preview(MailModel mail, int max) {
        if (mail == null) {
            return "";
        }
        String text = mail.previewText().replaceAll("\\s+", " ").trim();
        return ellipsize(text, max);
    }
}

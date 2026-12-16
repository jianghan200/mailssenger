package com.mailssenger.util;

import com.mailssenger.R;

import java.util.Locale;

/**
 * Deterministic avatar choice for an email address. The legacy code indexed
 * the avatar array with {@code email.charAt(1)}, which crashed on short or
 * empty strings; a hash over the whole address is stable and safe.
 */
public final class AvatarUtil {

    private static final int[] HEADS = {
            R.drawable.h0, R.drawable.h1, R.drawable.h2, R.drawable.h3, R.drawable.h4,
            R.drawable.h5, R.drawable.h6, R.drawable.h7, R.drawable.h8, R.drawable.h9,
            R.drawable.h10, R.drawable.h11, R.drawable.h12, R.drawable.h13, R.drawable.h14,
            R.drawable.h15, R.drawable.h16, R.drawable.h17, R.drawable.h18
    };

    private AvatarUtil() {
    }

    public static int avatarFor(String email) {
        if (email == null) {
            return HEADS[0];
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        int hash = 7;
        for (int i = 0; i < normalized.length(); i++) {
            hash = hash * 131 + normalized.charAt(i);
        }
        return HEADS[Math.floorMod(hash, HEADS.length)];
    }
}

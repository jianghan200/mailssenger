package com.mailssenger.model;

/**
 * How the compose screen was opened. Kept as constants instead of an enum for
 * easy use in Intent extras.
 */
public final class ComposeMode {
    public static final int NEW = 0;
    public static final int REPLY = 1;
    public static final int REPLY_ALL = 2;
    public static final int FORWARD = 3;

    private ComposeMode() {
    }
}

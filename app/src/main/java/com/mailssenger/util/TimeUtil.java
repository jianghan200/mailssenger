package com.mailssenger.util;

import android.content.Context;
import android.text.format.DateFormat;

import com.mailssenger.R;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Locale-aware time formatting for conversation rows, chat bubbles and mail headers. */
public final class TimeUtil {

    private TimeUtil() {
    }

    /** Compact timestamp for a conversation row: time today, "Yesterday", date otherwise. */
    public static String conversationTime(Context context, long time) {
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(time);
        if (sameDay(now, then)) {
            return DateFormat.getTimeFormat(context).format(new Date(time));
        }
        if (isYesterday(now, then)) {
            return context.getString(R.string.time_yesterday);
        }
        if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR)) {
            return formatSkeleton("MMMd", time);
        }
        return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date(time));
    }

    /** Timestamp shown in a chat bubble. */
    public static String chatTime(Context context, long time) {
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(time);
        String clock = DateFormat.getTimeFormat(context).format(new Date(time));
        if (sameDay(now, then)) {
            return clock;
        }
        if (isYesterday(now, then)) {
            return context.getString(R.string.time_yesterday) + " " + clock;
        }
        if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR)) {
            String date = formatSkeleton("MMMd", time);
            return date + " " + clock;
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(time));
    }

    /** Full date + time used in the mail detail header. */
    public static String fullTime(long time) {
        return java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, Locale.getDefault())
                .format(new Date(time));
    }

    /** Date used in quoted "On ... wrote:" reply intros and forwarded headers. */
    public static String quoteDate(long time) {
        return formatSkeleton("EEE d MMM y Hm", time);
    }

    /** Uses the platform's best locale-aware pattern for a skeleton. */
    private static String formatSkeleton(String skeleton, long time) {
        Locale locale = Locale.getDefault();
        String pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton);
        return new SimpleDateFormat(pattern, locale).format(new Date(time));
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    private static boolean isYesterday(Calendar now, Calendar then) {
        Calendar yesterday = (Calendar) now.clone();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        return sameDay(yesterday, then);
    }
}

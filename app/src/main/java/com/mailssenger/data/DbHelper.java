package com.mailssenger.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * SQLite schema for the mail cache and contacts.
 *
 * <p>The 2014 release used a different xUtils-generated database. This app uses
 * a new file name ("mailssenger-v2.db") so the two schemas can never collide;
 * no data migration from the incomplete legacy schema is attempted, which is
 * documented in docs/LEGACY_ANALYSIS.md.</p>
 */
public class DbHelper extends SQLiteOpenHelper {

    public static final String DB_NAME = "mailssenger-v2.db";
    public static final int DB_VERSION = 1;

    public static final String TABLE_MAILS = "mails";
    public static final String TABLE_CONTACTS = "contacts";

    public DbHelper(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_MAILS + " ("
                + "id TEXT PRIMARY KEY NOT NULL,"
                + "account TEXT NOT NULL DEFAULT '',"
                + "folder TEXT NOT NULL DEFAULT '',"
                + "uid INTEGER NOT NULL DEFAULT -1,"
                + "message_id TEXT NOT NULL DEFAULT '',"
                + "from_who TEXT NOT NULL DEFAULT '',"
                + "to_who TEXT NOT NULL DEFAULT '',"
                + "cc_who TEXT NOT NULL DEFAULT '',"
                + "bcc_who TEXT NOT NULL DEFAULT '',"
                + "subject TEXT NOT NULL DEFAULT '',"
                + "content TEXT NOT NULL DEFAULT '',"
                + "html TEXT NOT NULL DEFAULT '',"
                + "time INTEGER NOT NULL DEFAULT 0,"
                + "seen INTEGER NOT NULL DEFAULT 0,"
                + "outgoing INTEGER NOT NULL DEFAULT 0,"
                + "peer_email TEXT NOT NULL DEFAULT '',"
                + "peer_name TEXT NOT NULL DEFAULT '',"
                + "attachments TEXT NOT NULL DEFAULT '[]',"
                + "in_reply_to TEXT NOT NULL DEFAULT '',"
                + "refs TEXT NOT NULL DEFAULT ''"
                + ")");
        db.execSQL("CREATE INDEX idx_mails_time ON " + TABLE_MAILS + "(time DESC)");
        db.execSQL("CREATE INDEX idx_mails_peer ON " + TABLE_MAILS + "(peer_email, time)");
        db.execSQL("CREATE TABLE " + TABLE_CONTACTS + " ("
                + "email TEXT PRIMARY KEY NOT NULL,"
                + "name TEXT NOT NULL DEFAULT '',"
                + "manual INTEGER NOT NULL DEFAULT 0"
                + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Only pre-release schema versions can reach this point; rebuilding the
        // cache is safe because the server remains the source of truth.
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_MAILS);
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_CONTACTS);
        onCreate(db);
    }
}

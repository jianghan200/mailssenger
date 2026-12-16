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
    public static final int DB_VERSION = 2;

    public static final String TABLE_MAILS = "mails";
    public static final String TABLE_CONTACTS = "contacts";
    public static final String TABLE_FOLDER_STATES = "folder_states";
    public static final String TABLE_TOMBSTONES = "deleted_mail_ids";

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
                + "uid_validity INTEGER NOT NULL DEFAULT 0,"
                + "server_saved INTEGER NOT NULL DEFAULT 1,"
                + "message_id TEXT NOT NULL DEFAULT '',"
                + "from_who TEXT NOT NULL DEFAULT '',"
                + "reply_to TEXT NOT NULL DEFAULT '',"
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
        createAuxTables(db);
    }

    private void createAuxTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_FOLDER_STATES + " ("
                + "account TEXT NOT NULL,"
                + "folder TEXT NOT NULL,"
                + "uid_validity INTEGER NOT NULL DEFAULT 0,"
                + "updated_at INTEGER NOT NULL DEFAULT 0,"
                + "PRIMARY KEY (account, folder)"
                + ")");
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_TOMBSTONES + " ("
                + "id TEXT PRIMARY KEY NOT NULL,"
                + "deleted_at INTEGER NOT NULL DEFAULT 0"
                + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE " + TABLE_MAILS
                    + " ADD COLUMN uid_validity INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE " + TABLE_MAILS
                    + " ADD COLUMN server_saved INTEGER NOT NULL DEFAULT 1");
            db.execSQL("ALTER TABLE " + TABLE_MAILS
                    + " ADD COLUMN reply_to TEXT NOT NULL DEFAULT ''");
            // Old synthetic ids were derived from UID, which is not stable across
            // UIDVALIDITY changes. Drop those rows; they refetch on next sync.
            db.execSQL("DELETE FROM " + TABLE_MAILS + " WHERE id LIKE 'noid:%'");
            // Local sent placeholders had no server copy yet.
            db.execSQL("UPDATE " + TABLE_MAILS
                    + " SET server_saved = 0 WHERE outgoing = 1 AND uid < 0");
            createAuxTables(db);
        } else {
            // Any future pre-release schema change can safely rebuild the cache;
            // the mailbox server remains the source of truth.
            db.execSQL("DROP TABLE IF EXISTS " + TABLE_MAILS);
            db.execSQL("DROP TABLE IF EXISTS " + TABLE_CONTACTS);
            db.execSQL("DROP TABLE IF EXISTS " + TABLE_FOLDER_STATES);
            db.execSQL("DROP TABLE IF EXISTS " + TABLE_TOMBSTONES);
            onCreate(db);
        }
    }
}

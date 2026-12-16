package com.mailssenger.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mailssenger.model.AttachmentInfo;
import com.mailssenger.model.MailModel;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * CRUD for cached mails. All methods are synchronous; callers run them off the
 * main thread (or on a tiny single-row update from the UI thread).
 */
public class MailDao {

    private static final Type ATTACHMENT_LIST_TYPE = new TypeToken<List<AttachmentInfo>>() {
    }.getType();

    private final DbHelper helper;
    private final Gson gson = new Gson();
    private final Context appContext;

    public MailDao(Context context, DbHelper helper) {
        this.helper = helper;
        this.appContext = context.getApplicationContext();
    }

    public void save(MailModel mail) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.insertWithOnConflict(DbHelper.TABLE_MAILS, null, toValues(mail),
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public MailModel findById(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        Cursor cursor = helper.getReadableDatabase().query(DbHelper.TABLE_MAILS, null,
                "id = ?", new String[]{id}, null, null, null, "1");
        try {
            return cursor.moveToFirst() ? fromCursor(cursor) : null;
        } finally {
            cursor.close();
        }
    }

    /** Newest first; used to derive conversations and for search candidate scans. */
    public List<MailModel> listRecent(int limit) {
        Cursor cursor = helper.getReadableDatabase().query(DbHelper.TABLE_MAILS, null,
                null, null, null, null, "time DESC, id ASC", String.valueOf(Math.max(1, limit)));
        return readAll(cursor);
    }

    /** Oldest first, for one chat thread. Peer email must be lower-case. */
    public List<MailModel> listByPeer(String peerEmail) {
        if (peerEmail == null || peerEmail.isEmpty()) {
            return new ArrayList<>();
        }
        Cursor cursor = helper.getReadableDatabase().query(DbHelper.TABLE_MAILS, null,
                "peer_email = ?", new String[]{peerEmail.trim().toLowerCase(Locale.ROOT)},
                null, null, "time ASC, id ASC");
        return readAll(cursor);
    }

    public Set<String> getAllIds() {
        Set<String> ids = new HashSet<>();
        Cursor cursor = null;
        try {
            cursor = helper.getReadableDatabase().query(DbHelper.TABLE_MAILS,
                    new String[]{"id"}, null, null, null, null, null);
            while (cursor.moveToNext()) {
                ids.add(cursor.getString(0));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return ids;
    }

    /**
     * Searches subject, bodies, participants and the peer name. Uses SQLite
     * {@code instr} so user input never acts as a LIKE wildcard.
     */
    public List<MailModel> search(String query, int limit) {
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            return new ArrayList<>();
        }
        String clause = "instr(lower(subject), ?) > 0 OR instr(lower(content), ?) > 0"
                + " OR instr(lower(html), ?) > 0 OR instr(lower(from_who), ?) > 0"
                + " OR instr(lower(to_who), ?) > 0 OR instr(lower(cc_who), ?) > 0"
                + " OR instr(lower(peer_name), ?) > 0 OR instr(lower(peer_email), ?) > 0";
        String[] args = new String[]{needle, needle, needle, needle, needle, needle, needle, needle};
        Cursor cursor = helper.getReadableDatabase().query(DbHelper.TABLE_MAILS, null,
                clause, args, null, null, "time DESC, id ASC", String.valueOf(Math.max(1, limit)));
        return readAll(cursor);
    }

    public int delete(String id) {
        if (id == null) {
            return 0;
        }
        return helper.getWritableDatabase().delete(DbHelper.TABLE_MAILS, "id = ?", new String[]{id});
    }

    public void clear() {
        helper.getWritableDatabase().delete(DbHelper.TABLE_MAILS, null, null);
    }

    // ------------------------------------------------------------------
    // UIDVALIDITY epochs and local deletes
    // ------------------------------------------------------------------

    public long getFolderUidValidity(String account, String folder) {
        if (account == null || folder == null) {
            return 0;
        }
        Cursor cursor = helper.getReadableDatabase().query(DbHelper.TABLE_FOLDER_STATES,
                new String[]{"uid_validity"}, "account = ? AND folder = ?",
                new String[]{normalizeAccount(account), folder}, null, null, null, "1");
        try {
            return cursor.moveToFirst() ? cursor.getLong(0) : 0;
        } finally {
            cursor.close();
        }
    }

    public void saveFolderUidValidity(String account, String folder, long uidValidity) {
        if (account == null || folder == null) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put("account", normalizeAccount(account));
        values.put("folder", folder);
        values.put("uid_validity", uidValidity);
        values.put("updated_at", System.currentTimeMillis());
        helper.getWritableDatabase().insertWithOnConflict(DbHelper.TABLE_FOLDER_STATES, null,
                values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Marks cached UIDs in one folder as stale after its UIDVALIDITY changed. */
    public void invalidateFolderUids(String account, String folder) {
        if (account == null || folder == null) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put("uid", -1L);
        values.put("uid_validity", 0L);
        // Local-only sent placeholders use folder "SENT" and are left alone;
        // a later Sent-folder sync will re-adopt them by Message-ID.
        helper.getWritableDatabase().update(DbHelper.TABLE_MAILS, values,
                "account = ? AND folder = ?", new String[]{normalizeAccount(account), folder});
    }

    public boolean isTombstoned(String id) {
        if (id == null || id.isEmpty()) {
            return false;
        }
        Cursor cursor = helper.getReadableDatabase().query(DbHelper.TABLE_TOMBSTONES,
                new String[]{"id"}, "id = ?", new String[]{id}, null, null, null, "1");
        try {
            return cursor.moveToFirst();
        } finally {
            cursor.close();
        }
    }

    public void addTombstone(String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put("id", id);
        values.put("deleted_at", System.currentTimeMillis());
        helper.getWritableDatabase().insertWithOnConflict(DbHelper.TABLE_TOMBSTONES, null,
                values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void clearFolderStates() {
        helper.getWritableDatabase().delete(DbHelper.TABLE_FOLDER_STATES, null, null);
    }

    public void clearTombstones() {
        helper.getWritableDatabase().delete(DbHelper.TABLE_TOMBSTONES, null, null);
    }

    private static String normalizeAccount(String account) {
        return account.trim().toLowerCase(Locale.ROOT);
    }

    private List<MailModel> readAll(Cursor cursor) {
        List<MailModel> list = new ArrayList<>();
        try {
            while (cursor.moveToNext()) {
                list.add(fromCursor(cursor));
            }
        } finally {
            cursor.close();
        }
        return list;
    }

    private ContentValues toValues(MailModel m) {
        ContentValues values = new ContentValues();
        values.put("id", m.getId());
        values.put("account", m.getAccount().toLowerCase(Locale.ROOT));
        values.put("folder", m.getFolder());
        values.put("uid", m.getUid());
        values.put("uid_validity", m.getUidValidity());
        values.put("server_saved", m.isServerSaved() ? 1 : 0);
        values.put("message_id", m.getMessageId());
        values.put("from_who", m.getFromWho());
        values.put("reply_to", m.getReplyTo());
        values.put("to_who", m.getToWho());
        values.put("cc_who", m.getCcWho());
        values.put("bcc_who", m.getBccWho());
        values.put("subject", m.getSubject());
        values.put("content", m.getContent());
        values.put("html", m.getHtml());
        values.put("time", m.getTime());
        values.put("seen", m.isSeen() ? 1 : 0);
        values.put("outgoing", m.isOutgoing() ? 1 : 0);
        values.put("peer_email", m.getPeerEmail().toLowerCase(Locale.ROOT));
        values.put("peer_name", m.getPeerName());
        values.put("attachments", gson.toJson(m.getAttachments()));
        values.put("in_reply_to", m.getInReplyTo());
        values.put("refs", m.getReferences());
        return values;
    }

    private MailModel fromCursor(Cursor cursor) {
        MailModel m = new MailModel();
        m.setId(getString(cursor, "id"));
        m.setAccount(getString(cursor, "account"));
        m.setFolder(getString(cursor, "folder"));
        m.setUid(getLong(cursor, "uid"));
        m.setUidValidity(getLong(cursor, "uid_validity"));
        m.setServerSaved(getInt(cursor, "server_saved") != 0);
        m.setMessageId(getString(cursor, "message_id"));
        m.setFromWho(getString(cursor, "from_who"));
        m.setReplyTo(getString(cursor, "reply_to"));
        m.setToWho(getString(cursor, "to_who"));
        m.setCcWho(getString(cursor, "cc_who"));
        m.setBccWho(getString(cursor, "bcc_who"));
        m.setSubject(getString(cursor, "subject"));
        m.setContent(getString(cursor, "content"));
        m.setHtml(getString(cursor, "html"));
        m.setTime(getLong(cursor, "time"));
        m.setSeen(getInt(cursor, "seen") != 0);
        m.setOutgoing(getInt(cursor, "outgoing") != 0);
        m.setPeerEmail(getString(cursor, "peer_email"));
        m.setPeerName(getString(cursor, "peer_name"));
        m.setInReplyTo(getString(cursor, "in_reply_to"));
        m.setReferences(getString(cursor, "refs"));
        m.setAttachments(parseAttachments(getString(cursor, "attachments")));
        return m;
    }

    private List<AttachmentInfo> parseAttachments(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            List<AttachmentInfo> parsed = gson.fromJson(json, ATTACHMENT_LIST_TYPE);
            return parsed == null ? new ArrayList<>() : parsed;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static String getString(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        if (index < 0) {
            return "";
        }
        String value = cursor.getString(index);
        return value == null ? "" : value;
    }

    private static long getLong(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        return index < 0 ? 0 : cursor.getLong(index);
    }

    private static int getInt(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        return index < 0 ? 0 : cursor.getInt(index);
    }
}

package com.mailssenger.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.mailssenger.model.ContactModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** CRUD for the local contact list. Emails are stored lower-case. */
public class ContactDao {

    private final DbHelper helper;

    public ContactDao(DbHelper helper) {
        this.helper = helper;
    }

    public ContactModel findById(String email) {
        if (email == null || email.trim().isEmpty()) {
            return null;
        }
        Cursor cursor = helper.getReadableDatabase().query(DbHelper.TABLE_CONTACTS, null,
                "email = ?", new String[]{normalize(email)}, null, null, null, "1");
        try {
            return cursor.moveToFirst() ? fromCursor(cursor) : null;
        } finally {
            cursor.close();
        }
    }

    public List<ContactModel> listAll() {
        Cursor cursor = helper.getReadableDatabase().query(DbHelper.TABLE_CONTACTS, null,
                null, null, null, null, "name COLLATE NOCASE ASC, email COLLATE NOCASE ASC");
        return readAll(cursor);
    }

    public void save(ContactModel contact) {
        if (contact == null || contact.getEmail().trim().isEmpty()) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put("email", normalize(contact.getEmail()));
        values.put("name", contact.getName().trim());
        values.put("manual", contact.isManual() ? 1 : 0);
        helper.getWritableDatabase().insertWithOnConflict(DbHelper.TABLE_CONTACTS, null, values,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    /**
     * Inserts a contact discovered in mail headers, or refreshes the display
     * name of an auto-created contact. Manually added/renamed contacts are never
     * overwritten by mail headers.
     */
    public void upsertAuto(String email, String name) {
        if (email == null || email.trim().isEmpty()) {
            return;
        }
        String normalized = normalize(email);
        String cleanName = name == null ? "" : name.trim();
        ContactModel existing = findById(normalized);
        if (existing == null) {
            save(new ContactModel(normalized, cleanName, false));
        } else if (!existing.isManual() && !cleanName.isEmpty()
                && !cleanName.equals(existing.getName())) {
            existing.setName(cleanName);
            save(existing);
        }
    }

    public int delete(String email) {
        if (email == null) {
            return 0;
        }
        return helper.getWritableDatabase().delete(DbHelper.TABLE_CONTACTS,
                "email = ?", new String[]{normalize(email)});
    }

    public void clear() {
        helper.getWritableDatabase().delete(DbHelper.TABLE_CONTACTS, null, null);
    }

    public List<ContactModel> search(String query) {
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            return new ArrayList<>();
        }
        Cursor cursor = helper.getReadableDatabase().query(DbHelper.TABLE_CONTACTS, null,
                "instr(lower(name), ?) > 0 OR instr(lower(email), ?) > 0",
                new String[]{needle, needle}, null, null,
                "name COLLATE NOCASE ASC, email COLLATE NOCASE ASC", "100");
        return readAll(cursor);
    }

    private List<ContactModel> readAll(Cursor cursor) {
        List<ContactModel> list = new ArrayList<>();
        try {
            while (cursor.moveToNext()) {
                list.add(fromCursor(cursor));
            }
        } finally {
            cursor.close();
        }
        return list;
    }

    private ContactModel fromCursor(Cursor cursor) {
        ContactModel model = new ContactModel();
        model.setEmail(cursor.getString(cursor.getColumnIndexOrThrow("email")));
        String name = cursor.getString(cursor.getColumnIndexOrThrow("name"));
        model.setName(name == null ? "" : name);
        model.setManual(cursor.getInt(cursor.getColumnIndexOrThrow("manual")) != 0);
        return model;
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}

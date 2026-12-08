package fr.noteit.local;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.Charset;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class NoteStore extends SQLiteOpenHelper {
    private static final int CHUNK_BYTES = 128 * 1024;
    private static final String[] NOTE_COLUMNS = {
            "id", "folder_id", boundedText("title"), boundedText("body"), "modified", "pinned", "trashed"
    };
    private static final Pattern WORD = Pattern.compile(
            "[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}]*"
                    + "(?:['’‐‑-][\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}]*)*");

    public static final class Note {
        public final long id;
        public final long folderId;
        public final String title;
        public final String body;
        public final long modified;
        public final boolean pinned;
        public final boolean trashed;

        private Note(Cursor cursor, String title, String body) {
            id = cursor.getLong(0);
            folderId = cursor.isNull(1) ? 0 : cursor.getLong(1);
            this.title = title;
            this.body = body;
            modified = cursor.getLong(4);
            pinned = cursor.getInt(5) != 0;
            trashed = cursor.getInt(6) != 0;
        }
    }

    public static final class Folder {
        public final long id;
        public final String name;

        private Folder(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public NoteStore(Context context) {
        super(context.getApplicationContext(),
                new File(context.getNoBackupFilesDir(), "notes.db").getAbsolutePath(), null, 3);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE folders ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "name TEXT NOT NULL, name_key TEXT NOT NULL UNIQUE)");
        db.execSQL("CREATE TABLE notes ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "folder_id INTEGER REFERENCES folders(id) ON DELETE SET NULL, "
                + "title TEXT NOT NULL, body TEXT NOT NULL, modified INTEGER NOT NULL, "
                + "pinned INTEGER NOT NULL DEFAULT 0 CHECK(pinned IN (0,1)), "
                + "trashed INTEGER NOT NULL DEFAULT 0 CHECK(trashed IN (0,1)))");
        db.execSQL("CREATE INDEX notes_listing ON notes "
                + "(trashed, pinned DESC, modified DESC, id DESC)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (newVersion == 3 && oldVersion == 1) return; // Version 1 already has the desired tables.
        if (newVersion == 3 && oldVersion == 2) {
            db.execSQL("DROP TABLE IF EXISTS previews");
            return;
        }
        throw new IllegalStateException("Migration manquante de " + oldVersion + " vers " + newVersion);
    }

    public long save(long id, long folderId, String title, String body) {
        ContentValues values = new ContentValues();
        values.put("title", title == null ? "" : title);
        values.put("body", body == null ? "[]" : body);
        values.put("modified", System.currentTimeMillis());
        SQLiteDatabase db = getWritableDatabase();
        if (id == -1) {
            setFolderValue(values, folderId);
            return db.insertOrThrow("notes", null, values);
        }
        int changed = db.update("notes", values, "id = ?", idArgs(id));
        return changed == 1 ? id : -1;
    }

    public Note get(long id) {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor cursor = db.query("notes", NOTE_COLUMNS,
                "id = ?", idArgs(id), null, null, null)) {
            return cursor.moveToFirst() ? readNote(db, cursor) : null;
        }
    }

    public List<Note> list(boolean trashed) {
        List<Note> notes = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor cursor = db.query("notes", NOTE_COLUMNS,
                "trashed = ?", new String[]{trashed ? "1" : "0"}, null, null,
                "pinned DESC, modified DESC, id DESC")) {
            while (cursor.moveToNext()) {
                Note note = readNote(db, cursor);
                if (note != null && note.trashed == trashed) notes.add(note);
            }
        }
        return notes;
    }

    // Keep each row well within a CursorWindow. Oversized values carry their byte length.
    private static String boundedText(String column) {
        String size = "length(CAST(" + column + " AS BLOB))";
        return "CASE WHEN " + size + " > " + CHUNK_BYTES + " THEN " + size
                + " ELSE " + column + " END AS " + column;
    }

    private static Note readNote(SQLiteDatabase db, Cursor row) {
        if (row.getType(2) == Cursor.FIELD_TYPE_STRING && row.getType(3) == Cursor.FIELD_TYPE_STRING) {
            return new Note(row, row.getString(2), row.getString(3));
        }
        // All pieces and metadata must come from the same revision, even if another editor saves.
        db.beginTransactionNonExclusive();
        try (Cursor current = db.query("notes", NOTE_COLUMNS, "id = ?", idArgs(row.getLong(0)),
                null, null, null)) {
            Note note = null;
            if (current.moveToFirst()) {
                Charset encoding = Charset.forName(android.database.DatabaseUtils.stringForQuery(
                        db, "PRAGMA encoding", null));
                note = new Note(current, readField(db, current, 2, "title", encoding),
                        readField(db, current, 3, "body", encoding));
            }
            db.setTransactionSuccessful();
            return note;
        } finally {
            db.endTransaction();
        }
    }

    private static String readField(SQLiteDatabase db, Cursor row, int index, String column, Charset encoding) {
        if (row.getType(index) == Cursor.FIELD_TYPE_STRING) return row.getString(index);
        byte[] bytes = new byte[row.getInt(index)];
        String sql = "SELECT substr(CAST(" + column + " AS BLOB), ?, " + CHUNK_BYTES
                + ") FROM notes WHERE id = ?";
        String id = Long.toString(row.getLong(0));
        for (int offset = 0; offset < bytes.length;) {
            try (Cursor piece = db.rawQuery(sql, new String[]{Integer.toString(offset + 1), id})) {
                if (!piece.moveToFirst()) throw new IllegalStateException("Champ de note introuvable.");
                byte[] slice = piece.getBlob(0);
                if (slice.length != Math.min(CHUNK_BYTES, bytes.length - offset)) {
                    throw new IllegalStateException("Champ de note incomplet.");
                }
                System.arraycopy(slice, 0, bytes, offset, slice.length);
                offset += slice.length;
            }
        }
        // Decoding once also preserves characters spanning two pieces.
        return new String(bytes, encoding);
    }

    public List<Folder> folders() {
        List<Folder> folders = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query("folders", new String[]{"id", "name"},
                null, null, null, null, "name COLLATE LOCALIZED, id")) {
            while (cursor.moveToNext()) {
                folders.add(new Folder(cursor.getLong(0), cursor.getString(1)));
            }
        }
        return folders;
    }

    public long addFolder(String name) {
        return createFolderAndMove(name, Collections.emptyList());
    }

    public long createFolderAndMove(String name, Collection<Long> ids) {
        String displayName = name == null ? "" : name.trim();
        if (displayName.isEmpty()) {
            throw new IllegalArgumentException("Le nom du dossier est vide.");
        }
        String key = folderKey(displayName);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long id;
            try (Cursor cursor = db.query("folders", new String[]{"id"}, "name_key = ?",
                    new String[]{key}, null, null, null)) {
                if (cursor.moveToFirst()) {
                    id = cursor.getLong(0);
                } else {
                    ContentValues values = new ContentValues();
                    values.put("name", displayName);
                    values.put("name_key", key);
                    id = db.insertOrThrow("folders", null, values);
                }
            }
            if (!ids.isEmpty()) {
                ContentValues values = new ContentValues();
                setFolderValue(values, id);
                applyToNotes(db, ids, false, values);
            }
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    private static String folderKey(String name) {
        return Normalizer.normalize(name.toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
    }

    public boolean renameFolder(long id, String name) {
        String display = name.trim();
        if (display.isEmpty()) return false;
        ContentValues update = new ContentValues();
        update.put("name", display);
        update.put("name_key", folderKey(display));
        return getWritableDatabase().updateWithOnConflict("folders", update, "id = ?", idArgs(id),
                SQLiteDatabase.CONFLICT_IGNORE) == 1;
    }

    public void deleteFolder(long id) {
        // The foreign key resets folder_id to NULL on all affected notes, including trashed ones.
        getWritableDatabase().delete("folders", "id = ?", idArgs(id));
    }

    public void move(long id, long folderId) {
        move(Collections.singletonList(id), folderId);
    }

    public void move(Collection<Long> ids, long folderId) {
        ContentValues values = new ContentValues();
        setFolderValue(values, folderId);
        changeNotes(ids, false, values);
    }

    public void pin(long id, boolean pinned) {
        pin(Collections.singletonList(id), pinned);
    }

    public void pin(Collection<Long> ids, boolean pinned) {
        ContentValues values = new ContentValues();
        values.put("pinned", pinned);
        changeNotes(ids, false, values);
    }

    public void trash(long id, boolean trashed) {
        trash(Collections.singletonList(id), trashed);
    }

    public void trash(Collection<Long> ids, boolean trashed) {
        ContentValues values = new ContentValues();
        values.put("trashed", trashed);
        changeNotes(ids, !trashed, values);
    }

    public void delete(long id) {
        delete(Collections.singletonList(id));
    }

    public void delete(Collection<Long> ids) {
        changeNotes(ids, true, null);
    }

    private void changeNotes(Collection<Long> ids, boolean fromTrash, ContentValues values) {
        if (ids.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            applyToNotes(db, ids, fromTrash, values);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void applyToNotes(SQLiteDatabase db, Collection<Long> ids, boolean fromTrash, ContentValues values) {
        // Leave room for the SET parameters under SQLite's older 999-variable limit.
        final int batchSize = 500;
        Iterator<Long> pending = ids.iterator();
        String scope = fromTrash ? "trashed = 1" : "trashed = 0";
        while (pending.hasNext()) {
            List<String> batch = new ArrayList<>(Math.min(ids.size(), batchSize));
            while (pending.hasNext() && batch.size() < batchSize) {
                batch.add(Long.toString(pending.next()));
            }
            String placeholders = String.join(",", Collections.nCopies(batch.size(), "?"));
            String where = scope + " AND id IN (" + placeholders + ")";
            String[] args = batch.toArray(new String[0]);
            if (values == null) db.delete("notes", where, args);
            else db.update("notes", values, where, args);
        }
    }

    private static void setFolderValue(ContentValues values, long folderId) {
        if (folderId == 0) {
            values.putNull("folder_id");
        } else {
            values.put("folder_id", folderId);
        }
    }

    private static String[] idArgs(long id) {
        return new String[]{Long.toString(id)};
    }

    public static String plainText(String body) {
        if (body == null || body.isEmpty()) return "";
        try {
            JSONArray blocks = new JSONArray(body);
            StringBuilder plain = new StringBuilder();
            for (int i = 0; i < blocks.length(); i++) {
                JSONObject block = blocks.optJSONObject(i);
                if (block == null || block.isNull("text")) continue;
                String text = block.optString("text", "");
                if (text.isEmpty()) continue;
                if (plain.length() > 0) plain.append('\n');
                plain.append(text);
            }
            return plain.toString();
        } catch (JSONException e) {
            return body;
        }
    }

    public static int wordCount(String title, String body) {
        return countWords(title) + countWords(plainText(body));
    }

    private static int countWords(String text) {
        if (text == null || text.isEmpty()) return 0;
        int count = 0;
        Matcher words = WORD.matcher(text);
        while (words.find()) count++;
        return count;
    }
}

package local.apk2.apimode;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONException;

/** Stores API-mode state outside official chat storage. Use from a worker thread. */
public final class LocalStore implements AutoCloseable {
    private static final String KEY_ALIAS = "local.apk2.apimode.api-key.v1";
    private static final int NONCE_SIZE = 12;
    private static final int CHUNK_SIZE = 32_768;
    private static final byte KEY_FILE_VERSION = 1;
    private final SQLiteDatabase db;
    private final AtomicFile apiKeyFile;

    public LocalStore(Context context) {
        File directory = new File(context.getApplicationContext().getNoBackupFilesDir(), "local-apimode");
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IllegalStateException("Cannot create API-mode storage");
        }
        apiKeyFile = new AtomicFile(new File(directory, "key.enc"));
        db = SQLiteDatabase.openOrCreateDatabase(new File(directory, "snapshots.db"), null);
        try {
            db.beginTransaction();
            try {
                initializeSchema();
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (RuntimeException error) {
            db.close();
            throw error;
        }
    }

    private void initializeSchema() {
        db.execSQL("CREATE TABLE IF NOT EXISTS api_snapshots (id TEXT PRIMARY KEY NOT NULL, source TEXT NOT NULL, saved INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS api_snapshots_source ON api_snapshots(source, saved)");
        db.execSQL("CREATE TABLE IF NOT EXISTS api_snapshot_chunks (id TEXT NOT NULL, seq INTEGER NOT NULL, part TEXT NOT NULL, PRIMARY KEY (id, seq))");
        db.execSQL("CREATE TABLE IF NOT EXISTS api_settings (name TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)");
        if (db.getVersion() < 2) {
            db.execSQL("ALTER TABLE api_snapshots ADD COLUMN title TEXT NOT NULL DEFAULT ''");
            db.setVersion(2);
        }
        if (db.getVersion() < 3) {
            // Keep only the UUID. A queued writer may have opened its own connection before deletion.
            db.execSQL("CREATE TABLE api_deleted_sessions (id TEXT PRIMARY KEY NOT NULL)");
            db.execSQL("CREATE TRIGGER reject_deleted_session BEFORE INSERT ON api_snapshots "
                    + "WHEN EXISTS (SELECT 1 FROM api_deleted_sessions WHERE id = NEW.id) "
                    + "BEGIN SELECT RAISE(ABORT, 'Local API conversation was deleted'); END");
            db.setVersion(3);
        }
        if (db.getVersion() < 4) {
            db.execSQL("CREATE TABLE api_drawer (id TEXT PRIMARY KEY, activity INTEGER NOT NULL, visible INTEGER NOT NULL, pinned INTEGER NOT NULL DEFAULT 0, alias TEXT)");
            db.execSQL("INSERT INTO api_drawer(id,activity,visible) SELECT id,saved,-1 FROM api_snapshots");
            db.setVersion(4);
        }
        if (db.getVersion() < 5) {
            // Files API uploads of deleted conversations, kept until DELETE /files succeeds.
            db.execSQL("CREATE TABLE api_file_deletes (file_id TEXT PRIMARY KEY NOT NULL, queued INTEGER NOT NULL)");
            db.setVersion(5);
        }
    }

    public void save(Conversation value) { save(value, 0); }

    public void save(Conversation value, long activity) {
        ContentValues row = new ContentValues(4);
        row.put("id", value.id());
        row.put("source", value.source());
        row.put("title", value.title());
        row.put("saved", System.currentTimeMillis());
        String json = value.serialize();
        db.beginTransaction();
        try {
            if (db.insertWithOnConflict("api_snapshots", null, row, SQLiteDatabase.CONFLICT_REPLACE) == -1) {
                throw new IllegalStateException("Could not save local API conversation");
            }
            indexSave(value, activity);
            db.delete("api_snapshot_chunks", "id = ?", new String[]{value.id()});
            // Bound each row below CursorWindow's size limit without splitting surrogate pairs.
            for (int from = 0, seq = 0; from < json.length(); seq++) {
                int end = Math.min(from + CHUNK_SIZE, json.length());
                if (end < json.length() && Character.isHighSurrogate(json.charAt(end - 1))) end--;
                ContentValues part = new ContentValues(3);
                part.put("id", value.id());
                part.put("seq", seq);
                part.put("part", json.substring(from, end));
                db.insertOrThrow("api_snapshot_chunks", null, part);
                from = end;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public Conversation load(String id) throws JSONException {
        UUID.fromString(id);
        db.beginTransactionNonExclusive();
        try (Cursor cursor = db.query("api_snapshot_chunks", new String[]{"seq", "part"}, "id = ?", new String[]{id},
                null, null, "seq ASC")) {
            StringBuilder json = new StringBuilder();
            for (int seq = 0; cursor.moveToNext(); seq++) {
                if (cursor.getInt(0) != seq) throw new IllegalStateException("Local conversation chunks are incomplete");
                json.append(cursor.getString(1));
            }
            Conversation result = json.length() == 0 ? null : Conversation.load(json.toString());
            if (result != null) try (Cursor alias = db.rawQuery("SELECT alias FROM api_drawer WHERE id=?", new String[]{id})) {
                if (alias.moveToFirst() && !alias.isNull(0)) result = result.withTitle(alias.getString(0));
            }
            db.setTransactionSuccessful();
            return result;
        } finally {
            db.endTransaction();
        }
    }

    public List<String> listSnapshots(String source) {
        List<String> ids = new ArrayList<>();
        try (Cursor cursor = db.query("api_snapshots", new String[]{"id"}, "source = ?", new String[]{source},
                null, null, "saved DESC, id ASC")) {
            while (cursor.moveToNext()) ids.add(cursor.getString(0));
        }
        return ids;
    }

    /** One row of the settings conversation list. */
    public static final class Summary {
        public final String id;
        public final String source;
        public final String title;
        public final long saved;
        public final long pinned;
        public final boolean legacyTitle;

        Summary(Cursor c) {
            id = c.getString(0); source = c.getString(1); title = c.getString(2);
            saved = c.getLong(3); pinned = c.getLong(4); legacyTitle = c.isNull(5) && !source.isEmpty() && "Local API chat".equals(title);
        }
    }

    private void indexSave(Conversation value, long activity) {
        String id = value.id();
        db.execSQL("INSERT OR IGNORE INTO api_drawer(id,activity,visible) VALUES (?,?,0)", new Object[]{id, activity});
        db.execSQL("UPDATE api_drawer SET visible=?,activity=MAX(activity,?) WHERE id=?",
                new Object[]{value.hasApiHistory() ? 1 : 0, activity, id});
    }

    private List<Summary> summaries(boolean drawer) {
        String sql = "SELECT s.id,s.source,COALESCE(d.alias,s.title)," + (drawer ? "d.activity" : "s.saved") + ",d.pinned,d.alias "
                + "FROM api_snapshots s JOIN api_drawer d ON d.id=s.id " + (drawer ? "WHERE d.visible=1 " : "") + "ORDER BY 4 DESC,s.id";
        List<Summary> rows = new ArrayList<>();
        try (Cursor c = db.rawQuery(sql, null)) { while (c.moveToNext()) rows.add(new Summary(c)); }
        return rows;
    }

    public List<Summary> listAll() { return summaries(false); }

    public List<Summary> listDrawer() {
        List<String> legacy = new ArrayList<>();
        try (Cursor c = db.rawQuery("SELECT id FROM api_drawer WHERE visible=-1", null)) {
            while (c.moveToNext()) legacy.add(c.getString(0));
        }
        for (String id : legacy) {
            try {
                Conversation old = load(id);
                db.execSQL("UPDATE api_drawer SET visible=? WHERE id=? AND visible=-1",
                        new Object[]{old != null && old.hasApiHistory() ? 1 : 0, id});
            } catch (JSONException ignored) { /* Leave unreadable snapshots accessible from settings. */ }
        }
        return summaries(true);
    }

    /** Adopt the first known source title without overwriting a manual rename or a later snapshot. */
    public void inheritTitle(String id, String title) {
        db.execSQL("UPDATE api_drawer SET alias=? WHERE id=? AND alias IS NULL AND EXISTS "
                + "(SELECT 1 FROM api_snapshots s WHERE s.id=api_drawer.id AND s.title='Local API chat')", new Object[]{title,id});
    }

    public void editDrawer(String id, String title, Boolean pin) {
        ContentValues row = new ContentValues();
        if (title != null) row.put("alias", title);
        if (pin != null) row.put("pinned", pin ? System.currentTimeMillis() : 0L);
        if (db.update("api_drawer", row, "id=? AND visible=1", new String[]{id}) != 1)
            throw new IllegalStateException("Conversation no longer available");
    }

    public void delete(String id) {
        UUID.fromString(id);
        db.beginTransaction();
        try {
            Object[] args = {id};
            queueFileDeletes(uploadedFiles(id));
            db.execSQL("INSERT OR IGNORE INTO api_deleted_sessions(id) VALUES (?)", args);
            db.execSQL("DELETE FROM api_drawer WHERE id = ?", args);
            db.execSQL("DELETE FROM api_snapshot_chunks WHERE id = ?", args);
            db.execSQL("DELETE FROM api_snapshots WHERE id = ?", args);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * File IDs in the stored snapshot, read inside the caller's transaction. An unreadable snapshot
     * yields none rather than blocking the deletion.
     */
    private Collection<String> uploadedFiles(String id) {
        StringBuilder json = new StringBuilder();
        try (Cursor cursor = db.query("api_snapshot_chunks", new String[]{"part"}, "id = ?", new String[]{id},
                null, null, "seq ASC")) {
            while (cursor.moveToNext()) json.append(cursor.getString(0));
        }
        try {
            return json.length() == 0 ? new ArrayList<String>() : Conversation.load(json.toString()).fileIds();
        } catch (JSONException | RuntimeException e) {
            return new ArrayList<>();
        }
    }

    public void queueFileDeletes(Collection<String> fileIds) {
        long now = System.currentTimeMillis();
        for (String fileId : fileIds) {
            db.execSQL("INSERT OR IGNORE INTO api_file_deletes(file_id,queued) VALUES (?,?)", new Object[]{fileId, now});
        }
    }

    public List<String> pendingFileDeletes() {
        List<String> ids = new ArrayList<>();
        try (Cursor c = db.rawQuery("SELECT file_id FROM api_file_deletes ORDER BY queued, file_id", null)) {
            while (c.moveToNext()) ids.add(c.getString(0));
        }
        return ids;
    }

    public void fileDeleted(String fileId) {
        db.execSQL("DELETE FROM api_file_deletes WHERE file_id = ?", new Object[]{fileId});
    }

    public String setting(String name, String fallback) {
        try (Cursor cursor = db.query("api_settings", new String[]{"value"}, "name = ?", new String[]{name}, null, null, null)) {
            return cursor.moveToNext() ? cursor.getString(0) : fallback;
        }
    }

    public void putSetting(String name, String value) {
        ContentValues row = new ContentValues(2);
        row.put("name", name);
        row.put("value", value);
        if (db.insertWithOnConflict("api_settings", null, row, SQLiteDatabase.CONFLICT_REPLACE) == -1) {
            throw new IllegalStateException("Could not save API setting");
        }
    }

    @Override public void close() { db.close(); }

    public synchronized void saveKey(String key) throws IOException, GeneralSecurityException {
        if (key == null || !key.matches("[A-Za-z0-9_\\-]{8,256}")) throw new IllegalArgumentException("Invalid API key format");
        KeyStore keys = openKeyStore();
        if (!keys.containsAlias(KEY_ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            generator.generateKey();
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secret(keys));
        byte[] nonce = cipher.getIV();
        if (nonce == null || nonce.length != NONCE_SIZE) throw new GeneralSecurityException("Unexpected key nonce");
        byte[] plaintext = key.getBytes(StandardCharsets.UTF_8);
        byte[] encrypted;
        try { encrypted = cipher.doFinal(plaintext); }
        finally { Arrays.fill(plaintext, (byte) 0); }
        FileOutputStream output = apiKeyFile.startWrite();
        try {
            output.write(KEY_FILE_VERSION);
            output.write(nonce);
            output.write(encrypted);
            apiKeyFile.finishWrite(output);
        } catch (IOException | RuntimeException error) {
            apiKeyFile.failWrite(output);
            throw error;
        }
    }

    public synchronized String readKey() throws IOException, GeneralSecurityException {
        byte[] data;
        try { data = apiKeyFile.readFully(); }
        catch (FileNotFoundException absent) { return null; }
        if (data.length < 1 + NONCE_SIZE + 16 || data.length > 1 + NONCE_SIZE + 16 + 256 || data[0] != KEY_FILE_VERSION) {
            throw new GeneralSecurityException("Unreadable key file");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, secret(openKeyStore()), new GCMParameterSpec(128, data, 1, NONCE_SIZE));
        byte[] plaintext = cipher.doFinal(data, 1 + NONCE_SIZE, data.length - 1 - NONCE_SIZE);
        try { return new String(plaintext, StandardCharsets.UTF_8); }
        finally { Arrays.fill(plaintext, (byte) 0); }
    }

    public synchronized void clearKey() throws IOException, GeneralSecurityException {
        KeyStore keys = openKeyStore();
        keys.deleteEntry(KEY_ALIAS);
        apiKeyFile.delete();
    }

    private static KeyStore openKeyStore() throws IOException, GeneralSecurityException {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        return keys;
    }

    private static SecretKey secret(KeyStore keys) throws GeneralSecurityException {
        java.security.Key stored = keys.getKey(KEY_ALIAS, null);
        if (!(stored instanceof SecretKey)) throw new GeneralSecurityException("API key must be entered again");
        return (SecretKey) stored;
    }
}

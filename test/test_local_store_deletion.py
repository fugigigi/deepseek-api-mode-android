"""Offline SQLite regression for LocalStore. Run with python test/test_local_store_deletion.py."""
import re
import sqlite3
import tempfile
import unittest
from pathlib import Path
from uuid import uuid4


ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / 'src/local/apk2/apimode/LocalStore.java').read_text(encoding='utf8')


def sql_in(method):
    """Execute the Java method's literal SQL, including concatenated trigger DDL."""
    body = SOURCE.split(method, 1)[1].split('\n    }', 1)[0]
    return [''.join(re.findall(r'"([^"]*)"', expr))
            for expr in re.findall(r'db\.execSQL\((.*?)\);\s*$', body, flags=re.M | re.S)]


DDL = sql_in('private void initializeSchema()')
DELETE = sql_in('public void delete(String id)')


def save(db, session, text):
    with db:
        db.execute('INSERT OR REPLACE INTO api_snapshots(id,source,saved,title) VALUES(?,?,0,?)',
                   (session, 'same-host-chat', text))
        db.execute('INSERT OR REPLACE INTO api_snapshot_chunks VALUES(?,0,?)', (session, text))


def delete(db, session):
    with db:
        for sql in DELETE:
            db.execute(sql, (session,))


class LocalStoreDeletion(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = Path(temp.name) / 'snapshots.db'
        self.db = self.connect()
        self.session = str(uuid4())
        # Start with a populated v2 database, then install the actual v3 schema.
        migration = next(i for i, sql in enumerate(DDL) if 'CREATE TABLE api_deleted_sessions' in sql)
        for sql in DDL[:migration]:
            self.db.execute(sql)
        save(self.db, self.session, 'original')
        for sql in DDL[migration:]:
            self.db.execute(sql)

        self.db.commit()  # Publish the populated migration before opening the second connection.

    def connect(self):
        db = sqlite3.connect(self.path, timeout=0)
        self.addCleanup(db.close)
        return db

    def assertAbsent(self, db):
        for table in ('api_snapshots', 'api_snapshot_chunks'):
            self.assertIsNone(db.execute(f'SELECT 1 FROM {table} WHERE id=?', (self.session,)).fetchone())

    def test_old_writer_before_and_after_commit(self):
        old = self.connect()
        save(old, self.session, 'last write before delete')
        with self.db:
            self.db.execute('BEGIN IMMEDIATE')
            for sql in DELETE:
                self.db.execute(sql, (self.session,))
            with self.assertRaisesRegex(sqlite3.OperationalError, 'locked'):
                save(old, self.session, 'writer races deletion')
        # Retry on both the existing connection and a newly opened connection.
        for db in (old, self.connect()):
            with self.assertRaisesRegex(sqlite3.IntegrityError, 'was deleted'):
                save(db, self.session, 'late stream result')
            self.assertAbsent(db)

    def test_failed_delete_rolls_back_content_and_marker(self):
        self.db.execute("CREATE TRIGGER fail_delete BEFORE DELETE ON api_snapshots "
                        "BEGIN SELECT RAISE(ABORT, 'injected failure'); END")
        with self.assertRaisesRegex(sqlite3.IntegrityError, 'injected failure'):
            delete(self.db, self.session)
        self.assertEqual(('original',), self.db.execute('SELECT part FROM api_snapshot_chunks').fetchone())
        self.assertIsNone(self.db.execute('SELECT 1 FROM api_deleted_sessions').fetchone())
        save(self.db, self.session, 'still active')

    def test_sidebar_metadata_survives_save_and_is_removed_with_chat(self):
        row = (self.session, 0, -1, 0, None)
        self.assertEqual(row, self.db.execute('SELECT * FROM api_drawer').fetchone())
        self.db.execute('UPDATE api_drawer SET pinned=17,alias="Manual",activity=42,visible=1')
        save(self.db, self.session, 'automatic title')
        for sql, args in zip(sql_in('private void indexSave('), [(self.session, 0), (1, 0, self.session)]):
            self.db.execute(sql.split(', new Object')[0], args)
        self.assertEqual((42, 1, 17, 'Manual'), self.db.execute('SELECT activity,visible,pinned,alias FROM api_drawer').fetchone())
        delete(self.db, self.session)
        self.assertIsNone(self.db.execute('SELECT id FROM api_drawer').fetchone())

    def test_v5_file_delete_queue(self):
        self.assertTrue(any('CREATE TABLE api_file_deletes' in sql for sql in DDL))
        queue = sql_in('public void queueFileDeletes(')
        done = sql_in('public void fileDeleted(')
        with self.db:
            for file_id in ('file-a', 'file-b', 'file-a'):
                self.db.execute(queue[0], (file_id, 1))
        self.assertEqual([('file-a',), ('file-b',)],
                         self.db.execute('SELECT file_id FROM api_file_deletes ORDER BY file_id').fetchall())
        with self.db:
            self.db.execute(done[0], ('file-a',))
        self.assertEqual([('file-b',)], self.db.execute('SELECT file_id FROM api_file_deletes').fetchall())

    def test_repeat_delete_and_new_session_same_source(self):
        delete(self.db, self.session)
        delete(self.db, self.session)
        fresh = str(uuid4())
        save(self.db, fresh, 'new session')
        self.assertEqual([(fresh,)], self.db.execute('SELECT id FROM api_snapshots').fetchall())
        self.assertAbsent(self.db)


if __name__ == '__main__':
    unittest.main(verbosity=2)

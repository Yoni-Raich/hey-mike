"""python -m unittest tools.e2e_validation.test_two_devices"""
import sqlite3
import tempfile
import unittest
from pathlib import Path

from tools.e2e_validation.two_devices import difference, rows, same


class TwoDevicesTest(unittest.TestCase):
    def test_equal_stores_are_the_same(self):
        store = {'a': ('chat', 'Title', 'user', 'hello', 1)}
        self.assertTrue(same(difference(store, dict(store))))

    def test_a_lost_a_changed_and_a_doubled_message_are_each_named(self):
        left = {'a': ('chat', 'T', 'user', 'hello', 1), 'b': ('chat', 'T', 'assistant', 'yes', 2)}
        right = {'b': ('chat', 'T', 'assistant', 'no', 2), 'c': ('chat', 'T', 'assistant', 'no', 2)}
        diff = difference(left, right)
        self.assertEqual((['a'], ['c'], ['b'], (0, 1)), (diff['onlyLeft'], diff['onlyRight'], diff['different'], diff['twins']))
        self.assertFalse(same(diff))

    def test_a_chat_deleted_on_purpose_can_be_left_out(self):
        self.assertTrue(same(difference({'a': ('gone', 'T', 'user', 'x', 1)}, {}, skip=('gone',))))

    def test_only_finished_text_counts(self):
        with tempfile.TemporaryDirectory() as folder:
            db = sqlite3.connect(Path(folder) / 'x.db')
            db.execute('CREATE TABLE sessions(id, title)'); db.execute('CREATE TABLE messages(id, session, role, text, created, state)')
            db.execute("INSERT INTO sessions VALUES('s','T')")
            for n, (role, state) in enumerate([('user', 'complete'), ('assistant', 'streaming'), ('system', 'complete')]):
                db.execute('INSERT INTO messages VALUES(?,?,?,?,?,?)', (str(n), 's', role, 'x', n, state))
            db.commit(); db.close()
            self.assertEqual(['0'], list(rows(Path(folder) / 'x.db')))


if __name__ == '__main__':
    unittest.main()

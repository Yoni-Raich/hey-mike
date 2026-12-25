"""A QA desktop and the separate test app on one phone, paired over the USB cable. Synthetic data, scripted engines.

The desktop must already run with a driver script that ends in `follow <folder>/desk.txt` (QaDriver). The link goes
through `adb reverse`, so no port of this computer is opened to a network and no firewall rule is needed. What this
therefore does not show: Wi-Fi, a VPN, SSH and the phone's camera.

Used as a module: `with TwoDevices(serial, package, root, folder) as t: t.pair(); t.settle(); t.compare()`.
"""
import re
import sqlite3
import subprocess
import sys
import time
from collections import Counter
from pathlib import Path

if __package__ in (None, ''):
    sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from tools.e2e_validation.perf_phone import Phone

PORT = 'tcp:47652'
TEXT = """SELECT s.id, s.title, m.id, m.role, m.text, m.created FROM messages m JOIN sessions s ON s.id = m.session
          WHERE m.role IN ('user', 'assistant') AND m.state = 'complete'"""


def rows(database):
    """Every finished text message of one store, by message id: (chat, title, role, text, time)."""
    db = sqlite3.connect(f'file:{Path(database).as_posix()}?mode=ro', uri=True)
    try:
        return {row[2]: (row[0], row[1], row[3], row[4], row[5]) for row in db.execute(TEXT)}
    finally:
        db.close()


def whole(database):
    """Raises sqlite3.DatabaseError unless SQLite finds nothing wrong with the file."""
    db = sqlite3.connect(database)
    try:
        said = db.execute('PRAGMA quick_check').fetchone()[0]
        if said != 'ok': raise sqlite3.DatabaseError(said[:200])
    finally:
        db.close()


def difference(left, right, skip=()):
    """What two stores do not share. [skip] are chats deleted on one side on purpose."""
    left = {i: r for i, r in left.items() if r[0] not in skip}
    right = {i: r for i, r in right.items() if r[0] not in skip}
    def twins(side): return sum(n - 1 for n in Counter(side.values()).values() if n > 1)
    return {
        'messages': (len(left), len(right)),
        'onlyLeft': sorted(left.keys() - right.keys()), 'onlyRight': sorted(right.keys() - left.keys()),
        'different': sorted(i for i in left.keys() & right.keys() if left[i] != right[i]),
        # The same words at the same millisecond in the same chat under two ids: a message that arrived twice.
        'twins': (twins(left), twins(right)),
    }


def same(diff):
    return not (diff['onlyLeft'] or diff['onlyRight'] or diff['different'])


class TwoDevices:
    def __init__(self, serial, package, root, folder):
        self.phone, self.root, self.folder = Phone(serial, package), Path(root), Path(folder)
        self.steps, self.said = self.folder / 'desk.txt', self.root / 'drive' / 'drive.txt'

    def __enter__(self):
        self.phone.require_free(); self.cable(True)
        return self

    def __exit__(self, *_): self.cable(False)

    def adb(self, *args): return subprocess.run([self.phone.adb, '-s', self.phone.serial, *args], capture_output=True, timeout=120)

    def cable(self, on):
        """The link itself: off is what the phone sees when the network goes away."""
        self.adb('reverse', PORT, PORT) if on else self.adb('reverse', '--remove', PORT)

    # ---- The desktop ----

    def desk(self, line, wait=60):
        before = self.said.read_text('utf-8').count('\n') if self.said.exists() else 0
        with open(self.steps, 'a', encoding='utf-8', newline='\n') as out: out.write(line + '\n')
        end = time.time() + wait
        while time.time() < end:
            text = self.said.read_text('utf-8').split('\n')[:-1] if self.said.exists() else []
            if len(text) > before: return text[-1]
            time.sleep(.1)
        raise RuntimeError('the desktop did not answer: ' + line)

    # ---- The phone ----

    def app(self, op, **extras):
        self.phone.qa('--es', 'op', op, *(part for name, value in extras.items() for part in ('--es', name, "'" + value.replace("'", "'\\''") + "'")))

    def links(self):
        out = self.phone.sh('am', 'broadcast', '-n', f'{self.phone.package}/dev.androidagent.app.QaScriptReceiver', '--es', 'op', 'links')
        found = re.search(r'data="(.*)"', out, re.S)
        return found[1] if found else out

    def until(self, want, seconds=60):
        end = time.time() + seconds
        while time.time() < end:
            text = self.links()
            if want(text): return text
            time.sleep(.5)
        raise RuntimeError('still not so on the phone: ' + self.links()[:600])

    def pair(self):
        code = self.folder / 'invite.txt'; code.unlink(missing_ok=True)
        self.desk(f'invite 127.0.0.1 {code}')
        text = code.read_text('utf-8'); code.unlink()   # a secret for three minutes
        self.app('pair', text=text)
        return self.until(lambda t: re.search(r'answer=(paired|failed)', t))

    # ---- Both stores ----

    def stores(self):
        """Both stores. A copy made while the app writes can hold two moments at once: such a copy is made again."""
        for _ in range(10):
            try:
                self.copy()
                for name in ('phone.db', 'desk.db'): whole(self.folder / name)
                return rows(self.folder / 'phone.db'), rows(self.folder / 'desk.db')
            except sqlite3.DatabaseError as torn: last = torn; time.sleep(.5)
        raise RuntimeError(f'no whole copy in ten tries: {last}')

    def copy(self):
        """The phone's database comes through the debug build's own `run-as`."""
        for part in ('', '-wal'):
            here = self.folder / ('phone.db' + part); here.unlink(missing_ok=True)
            got = self.adb('exec-out', 'run-as', self.phone.package, 'cat', 'databases/sessions.db' + part).stdout
            if got and not got.startswith(b'cat:'): here.write_bytes(got)
            here = self.folder / ('desk.db' + part); here.unlink(missing_ok=True)
            source = self.root / 'node' / ('mike.db' + part)
            if source.exists(): here.write_bytes(source.read_bytes())
        (self.folder / 'phone.db-shm').unlink(missing_ok=True); (self.folder / 'desk.db-shm').unlink(missing_ok=True)

    def compare(self, skip=()): return difference(*self.stores(), skip=skip)

    def settle(self, seconds=240, skip=()):
        """Waits until both stores say the same. Returns the last comparison and the seconds it took."""
        start = time.time()
        while True:
            diff = self.compare(skip)
            if same(diff) or time.time() - start > seconds: return diff, round(time.time() - start, 1)
            time.sleep(2)

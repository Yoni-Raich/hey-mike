"""Performance of the separate Mike test package on one phone. Synthetic chats, no uiautomator.

  python tools/e2e_validation/perf_phone.py --serial S --out DIR prepare
  python tools/e2e_validation/perf_phone.py --serial S --out DIR cold|hot|open|scroll|stream|memory [--samples 20]
  python tools/e2e_validation/perf_phone.py --serial S --out DIR drawer --at X,Y

Each part takes about a minute and writes DIR/<part>.json. It refuses every package but
dev.androidagent.app.v<number>, and stops as soon as another app is in front or the phone is locked.
"""
import argparse
import json
import re
import subprocess
import sys
import time
import uuid
import hashlib
from pathlib import Path

if __package__ in (None, ''):
    sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from tools.e2e_validation.latency import frame_stats, gfx_summary, summary

ACTIVITY = 'dev.androidagent.app.MainActivity'
TEST_PACKAGE = re.compile(r'dev\.androidagent\.app\.v\d+')


def synthetic_chat(number):
    """The id `syntheticLibrary` gives chat [number]: Java's UUID.nameUUIDFromBytes."""
    raw = bytearray(hashlib.md5(f'qa-chat-{number}'.encode()).digest())
    raw[6] = raw[6] & 0x0f | 0x30
    raw[8] = raw[8] & 0x3f | 0x80
    return str(uuid.UUID(bytes=bytes(raw)))


def start_time(text):
    """TotalTime of one `am start -W`, or None when the start did not finish."""
    found = re.search(r'^TotalTime: (\d+)', text, re.M)
    return int(found[1]) if found and re.search(r'^Status: ok', text, re.M) else None


def total_pss(text):
    found = re.search(r'TOTAL PSS:\s*(\d+)', text) or re.search(r'^\s*TOTAL\s+(\d+)', text, re.M)
    return int(found[1]) if found else None


def front_package(text):
    found = re.search(r'(?:topResumedActivity|mResumedActivity|ResumedActivity)[=:]\s*ActivityRecord\{\S+ u(\d+) ([\w.]+)/', text)
    return (int(found[1]), found[2]) if found else None


class Phone:
    def __init__(self, serial, package, adb='adb'):
        if not TEST_PACKAGE.fullmatch(package):
            raise SystemExit(f'{package} is not a separate test package')
        self.serial, self.package, self.adb = serial, package, adb

    def sh(self, *args, timeout=60):
        run = subprocess.run([self.adb, '-s', self.serial, 'shell', *args], capture_output=True, text=True,
                             encoding='utf-8', errors='replace', timeout=timeout)
        if run.returncode: raise RuntimeError(f'{args[:3]}: {run.stderr.strip() or run.stdout.strip()}'[:400])
        return run.stdout

    def front(self):
        # Filtered on the phone, so no other app's activity details reach this computer.
        return front_package(self.sh("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'"))

    def locked(self):
        return 'true' in self.sh("dumpsys window | grep -m1 -oE 'mDreamingLockscreen=(true|false)|isKeyguardShowing=(true|false)' || true")

    def require_front(self):
        if self.locked(): raise SystemExit('STOPPED: the phone is locked')
        if self.front() != (0, self.package): raise SystemExit('STOPPED: another app is in front')

    def require_free(self):
        """Nobody seems to use the phone: the launcher or the test app is in front."""
        if self.locked(): raise SystemExit('STOPPED: the phone is locked')
        home = self.sh('cmd', 'package', 'resolve-activity', '--brief', '-c', 'android.intent.category.HOME', '-a', 'android.intent.action.MAIN')
        front = self.front()
        if front is None or front[1] not in (self.package, home.strip().splitlines()[-1].split('/')[0]):
            raise SystemExit('STOPPED: another app is in front')

    def home(self): self.sh('input', 'keyevent', 'KEYCODE_HOME')

    def start(self, chat=None, wait=True):
        # As the launcher starts it, or as a notification opens one chat in the window that is there.
        how = ['-f', '0x34000000', '--es', 'dev.androidagent.app.extra.OPEN_CHAT', chat] if chat else \
            ['-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-f', '0x10200000']
        return self.sh('am', 'start', *(['-W'] if wait else []), '-n', f'{self.package}/{ACTIVITY}', *how)

    def qa(self, *extras):
        out = self.sh('am', 'broadcast', '-n', f'{self.package}/dev.androidagent.app.QaScriptReceiver', *extras)
        if 'result=1' not in out: raise RuntimeError('QA receiver refused: ' + out.strip()[-200:])

    def pid(self): return self.sh(f'pidof {self.package} || true').strip()

    def kill(self):
        # The app's foreground service makes `am kill` a no-op, and force-stop turns accessibility off.
        # A debug build may end its own process; the service is not sticky, so nothing restarts it.
        self.home(); time.sleep(1)
        pid = self.pid()
        if pid: self.sh('run-as', self.package, 'kill', '-9', str(pid)); time.sleep(1.2)
        return not self.pid()

    def frames(self, action):
        self.sh('dumpsys', 'gfxinfo', self.package, 'reset')
        action()
        raw = self.sh('dumpsys', 'gfxinfo', self.package, 'framestats')
        return raw


def cold(p, a):
    times, not_killed = [], 0
    for _ in range(a.samples):
        if not p.kill(): not_killed += 1; continue
        text = p.start(); time.sleep(1)
        p.require_front()
        if 'LaunchState: COLD' in text: times.append(start_time(text))
        else: not_killed += 1
    good = [t for t in times if t is not None]
    return {'totalTimeMs': summary(good), 'values': times, 'processNotGone': not_killed,
            'limits': 'am start -W TotalTime: launch to first frame, not to loaded chats.'}


def hot(p, a):
    p.start(); times = []
    for _ in range(a.samples):
        p.home(); time.sleep(.8)
        times.append(start_time(p.start())); p.require_front(); time.sleep(.3)
    return {'totalTimeMs': summary([t for t in times if t is not None]), 'values': times}


def measured(p, a, action, before=lambda i: None, pause=0):
    raws, runs = [], []
    for i in range(a.samples):
        p.require_front(); before(i)
        raw = p.frames(lambda: (action(i), time.sleep(pause)))
        raws.append(raw); runs.append({**frame_stats(raw), 'counters': gfx_summary(raw)})
    return {'pooledFrames': frame_stats('\n'.join(raws)), 'longestFrameMs': summary([r['maxMs'] for r in runs if r['samples']]),
            'jankyFrames': sum(r['counters']['jankyFrames'] or 0 for r in runs),
            'renderedFrames': sum(r['counters']['renderedFrames'] or 0 for r in runs), 'runs': runs}


def open_chat(p, a):
    p.start(synthetic_chat(1)); time.sleep(1.5)
    # The big chat every other time; the longest frame of a sample is the stall a person sees.
    result = measured(p, a, lambda i: p.start(synthetic_chat(0), wait=False), before=lambda i: (p.start(synthetic_chat(1 + i)), time.sleep(.8)), pause=1.2)
    return {**result, 'action': 'open the 500 message chat from a 6 message chat'}


def size(p):
    width, height = map(int, re.findall(r'(\d+)x(\d+)', p.sh('wm', 'size'))[-1])
    return width, height


def scroll(p, a):
    w, h = size(p); p.start(synthetic_chat(0)); time.sleep(1.5)
    def fling(i):
        ends = (h * 35 // 100, h * 70 // 100) if i // 5 % 2 == 0 else (h * 70 // 100, h * 35 // 100)
        p.sh('input', 'swipe', str(w // 2), str(ends[0]), str(w // 2), str(ends[1]), '90')
    return {**measured(p, a, fling, pause=1.3), 'action': 'fling in the 500 message chat, five up then five down'}


def drawer(p, a):
    if not a.at: raise SystemExit('drawer needs --at X,Y: the open-chats button, read from a screenshot')
    x, y = a.at.split(','); p.start(synthetic_chat(1)); time.sleep(1.5)
    # The strip of chat beside the open drawer closes it. Back does so only from build 1323 on.
    wide, high = re.findall(r'(\d+)x(\d+)', p.sh('wm', 'size'))[-1]; beside = (str(int(wide) - 20), str(int(high) // 2))
    result = measured(p, a, lambda i: p.sh('input', 'tap', x, y), pause=.9,
                      before=lambda i: (p.sh('input', 'tap', *beside), time.sleep(.7), p.require_front()) if i else None)
    return {**result, 'action': 'open the drawer with 300 chats'}


def stream(p, a):
    p.start(synthetic_chat(0)); time.sleep(1.5); p.require_front()
    def send(i): p.qa('--es', 'op', 'send', '--es', 'chat', synthetic_chat(0), '--es', 'text', 'qa:long')
    a.samples = min(a.samples, 5)
    return {**measured(p, a, send, pause=8.5), 'action': 'a 6 second streamed reply in the 500 message chat (5 samples)'}


def memory(p, a):
    p.start(synthetic_chat(1)); time.sleep(3)
    first = total_pss(p.sh('dumpsys', 'meminfo', p.package))
    for i in range(50):
        p.start(synthetic_chat(i % 25), wait=False); time.sleep(.5)
        if i % 10 == 9: p.require_front()
    time.sleep(3)
    return {'pssKbBefore': first, 'pssKbAfter50Switches': total_pss(p.sh('dumpsys', 'meminfo', p.package))}


def prepare(p, a):
    # No prompt at each start, and no sound when a scripted turn ends.
    p.sh('pm', 'set-permission-flags', '--user', '0', p.package, 'android.permission.POST_NOTIFICATIONS', 'user-set', 'user-fixed')
    p.qa('--es', 'op', 'script', '--ez', 'on', 'true'); p.qa('--es', 'op', 'ready'); p.qa('--es', 'op', 'library', '--ei', 'chats', str(a.chats), '--ei', 'big', str(a.big))
    time.sleep(15 + a.chats // 40)
    return {'chats': a.chats, 'bigChat': a.big, 'processGone': p.kill()}


PARTS = {'prepare': prepare, 'cold': cold, 'hot': hot, 'open': open_chat, 'scroll': scroll, 'drawer': drawer, 'stream': stream, 'memory': memory}


def main():
    q = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    q.add_argument('part', choices=PARTS); q.add_argument('--serial', required=True); q.add_argument('--out', required=True)
    q.add_argument('--package', default='dev.androidagent.app.v1'); q.add_argument('--adb', default='adb')
    q.add_argument('--samples', type=int, default=20); q.add_argument('--at')
    q.add_argument('--chats', type=int, default=300); q.add_argument('--big', type=int, default=500)
    a = q.parse_args()
    p = Phone(a.serial, a.package, a.adb); p.require_free()
    version = re.search(r'versionName=(\S+)', p.sh(f'dumpsys package {a.package} | grep -m1 versionName'))
    started = time.time()
    try: result = PARTS[a.part](p, a)
    finally: p.home()
    out = Path(a.out); out.mkdir(parents=True, exist_ok=True)
    result = {'part': a.part, 'package': a.package, 'version': version and version[1], 'command': ' '.join(sys.argv[1:]).replace(a.serial, '<serial>'),
              'device': p.sh('getprop', 'ro.product.model').strip(), 'android': p.sh('getprop', 'ro.build.version.release').strip(),
              'seconds': round(time.time() - started), **result}
    (out / f'{a.part}.json').write_text(json.dumps(result, indent=1), encoding='utf-8')
    print(json.dumps({k: v for k, v in result.items() if k not in ('runs', 'values')}))


if __name__ == '__main__': main()

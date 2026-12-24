"""Walks the Android app on an emulator the way a person would, saves a screenshot of each screen and reports
crashes or missing controls.   python tools/android-smoke.py app.apk shots/   (needs adb and a booted device)
"""
import base64
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = 'app.pawcount.countdown'
APK, OUT = sys.argv[1], sys.argv[2]
os.makedirs(OUT, exist_ok=True)
problems = []
shot_no = 0


def adb(*args, check=False):
    r = subprocess.run(['adb', *args], capture_output=True, timeout=180)
    if check and r.returncode:
        raise RuntimeError('adb %s failed: %s' % (' '.join(args), r.stderr.decode(errors='replace')[:400]))
    return r.stdout.decode(errors='replace')


def nodes():
    """every element on screen as (label, centre x, centre y)"""
    for _ in range(4):
        adb('shell', 'rm', '-f', '/sdcard/ui.xml')
        adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
        xml = adb('shell', 'cat', '/sdcard/ui.xml')
        if xml.startswith('<?xml'):
            out = []
            for n in ET.fromstring(xml.encode()).iter('node'):
                box = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', n.get('bounds', ''))
                label = n.get('text') or n.get('content-desc')
                if box and label:
                    x1, y1, x2, y2 = map(int, box.groups())
                    out.append((label, (x1 + x2) // 2, (y1 + y2) // 2))
            return out
        time.sleep(1.5)
    return []


def size():
    m = re.findall(r'(\d+)x(\d+)', adb('shell', 'wm', 'size'))
    return tuple(map(int, m[-1])) if m else (1080, 2400)


def swipe_up():
    w, h = size()
    adb('shell', 'input', 'swipe', str(w // 2), str(int(h * 0.72)), str(w // 2), str(int(h * 0.3)), '300')
    time.sleep(1)


def tap(pattern, scrolls=0, required=True):
    """tap the first element whose text or description matches; scrolls down to look for it"""
    for i in range(scrolls + 1):
        for label, x, y in nodes():
            if re.search(pattern, label):
                adb('shell', 'input', 'tap', str(x), str(y))
                time.sleep(1.5)
                return True
        if i < scrolls:
            swipe_up()
    if required:
        seen = ', '.join(repr(n[0])[:40] for n in nodes()[:14])
        problems.append('could not find %r (on screen: %s)' % (pattern, seen))
        shot('missing')
    return False


def shot(name):
    global shot_no
    shot_no += 1
    path = os.path.join(OUT, '%02d-%s.png' % (shot_no, name))
    with open(path, 'wb') as f:
        f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=60).stdout)
    crash = adb('logcat', '-d', '-b', 'crash')
    if 'FATAL EXCEPTION' in crash and PKG in crash:
        problems.append('CRASH at %s:\n%s' % (name, crash[-3000:]))
        adb('logcat', '-b', 'crash', '-c')
        start()
    elif 'ANR in ' + PKG in adb('logcat', '-d', '-s', 'ActivityManager'):
        problems.append('app stopped responding at ' + name)


def start(link=None):
    if link:
        # the whole command is one string so the device shell does not split the link at "&"
        adb('shell', "am start -W -a android.intent.action.VIEW -d '%s' %s" % (link, PKG))
    else:
        adb('shell', 'monkey', '-p', PKG, '-c', 'android.intent.category.LAUNCHER', '1')
    time.sleep(3)


def back():
    adb('shell', 'input', 'keyevent', 'BACK')
    time.sleep(1.2)


def type_text(t):
    adb('shell', 'input', 'text', t.replace(' ', '%s'))
    time.sleep(1)
    adb('shell', 'input', 'keyevent', 'KEYCODE_ESCAPE')   # close the keyboard without leaving the screen
    time.sleep(0.8)


adb('install', '-r', '-g', APK, check=True)
adb('logcat', '-c')

# 1. first launch: the welcome pages
start()
shot('welcome')
tap(r"^Let.s go$")
shot('welcome-pick')
tap(r'^Choose ')
shot('welcome-person')
tap(r'^Mama$')
tap(r'^Continue$')
shot('welcome-reminders')
tap(r'^Maybe later$')

# 2. the new-countdown screens
shot('new-type')
tap(r'^Vet & grooming$', scrolls=2)
shot('new-type-picked')
back()
shot('home-empty')

# 3. a shared link for Twinkle the American Bully, then play with her
link = {'title': 'Twinkle day', 'type': 'gotcha', 'targetAt': '2031-05-05T10:00', 'timeZone': 'UTC', 'allDay': True,
        'recurrence': 'yearly', 'dog': {'breed': 'bully', 'name': 'Twinkle', 'sex': 'girl'}}
code = base64.urlsafe_b64encode(json.dumps(link).encode()).decode().rstrip('=')
start('pawcount://import?d=' + code)
shot('detail-twinkle')
for button in ['Treat', 'Feed', 'Water', 'Ball', 'Tickle']:
    tap(r'^%s$' % button)
    shot('play-' + button.lower())
    time.sleep(1.5)
for _ in range(3):
    swipe_up()
    shot('detail-scrolled')

# 4. home, memories, settings, the care log
back()
start()
shot('home')
start('pawcount://memories')
shot('memories')
tap(r'^Settings$')
shot('settings')
if tap(r'^Open the care log$', scrolls=6):
    shot('carelog-empty')
    if tap(r'^Add an entry$'):
        shot('carelog-add')
        tap(r'^Save$', scrolls=2)
        shot('carelog-saved')
    back()
if tap(r'^Sunny$', scrolls=7):          # choosing another app icon must not crash
    shot('icon-changed')
for _ in range(2):
    swipe_up()
    shot('settings-more')

# 5. harder conditions: big text and dark mode
adb('shell', 'settings', 'put', 'system', 'font_scale', '1.3')
adb('shell', 'cmd', 'uimode', 'night', 'yes')
adb('shell', 'am', 'force-stop', PKG)
start()
time.sleep(6)
shot('big-dark-home')
tap(r'^Twinkle day', scrolls=1, required=False)
shot('big-dark-detail')
start('pawcount://new')
shot('big-dark-new')
adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0')

with open(os.path.join(OUT, 'report.txt'), 'w', encoding='utf-8') as f:
    f.write('\n\n'.join(problems) or 'no problems found')
print('%d screenshots, %d problem(s)' % (shot_no, len(problems)))
for p in problems:
    print('PROBLEM:', p[:3000])
sys.exit(1 if problems else 0)

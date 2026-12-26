"""Does one workout on the disposable onepunch-qa emulator. Never on a phone.

The JVM tests already walk through every screen. This adds what they cannot show:
the installed APK on a real Android, a killed process, and an alarm that rings while
the app is in the background.

  emulator -avd onepunch-qa -port 5580 &
  ANDROID_HOME=... python3 scripts/check_android_ui.py

Install the debug APK first. The app must be empty: this script never clears data.
Pictures and report.json go to build/qa-android/.
"""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'build/qa-android'
APK = ROOT / 'android/app/build/outputs/apk/debug/app-debug.apk'
ADB = str(Path(os.environ['ANDROID_HOME']) / 'platform-tools/adb')
SERIAL = 'emulator-5580'
APP = 'app.onepunch'
EXERCISE = 'Desenvolvimento na máquina'
checks = []


def adb(*args, binary=False):
    result = subprocess.run([ADB, '-s', SERIAL, *args], check=True, capture_output=True, timeout=40)
    return result.stdout if binary else result.stdout.decode('utf-8', errors='replace').strip()


def shell(*args):
    return adb('shell', *args)


def screen():
    shell('uiautomator', 'dump', '/sdcard/onepunch-qa.xml')
    return ET.fromstring(adb('exec-out', 'cat', '/sdcard/onepunch-qa.xml')).iter('node')


def find(name, *, kind=None, timeout=12):
    """The middle of the first thing on screen that shows or says this name."""
    limit = time.monotonic() + timeout
    while True:
        for node in screen():
            # The app keeps a number and its unit together with a hard space.
            said = [node.get(key, '').replace('\u00a0', ' ') for key in ('text', 'content-desc')]
            if name not in said or (kind and node.get('class') != kind):
                continue
            left, top, right, bottom = map(int, re.findall(r'\d+', node.get('bounds')))
            if right > left and bottom > top:
                return (left + right) // 2, (top + bottom) // 2
        if time.monotonic() > limit:
            raise AssertionError(f'Not on screen: {name}')
        time.sleep(0.5)


def tap(name, **options):
    x, y = find(name, **options)
    shell('input', 'tap', str(x), str(y))
    time.sleep(0.6)


def type_text(name, text):
    tap(name)
    shell('input', 'text', text.replace(' ', '%s'))
    time.sleep(0.6)


def picture(name):
    (OUT / f'{name}.png').write_bytes(adb('exec-out', 'screencap', '-p', binary=True))


def stored(name):
    return json.loads(adb('exec-out', 'run-as', APP, 'cat', f'files/{name}.json'))


def session():
    return stored('session')['active']


def launch():
    shell('am', 'start', '-W', '-n', f'{APP}/.MainActivity')


def check(condition, description):
    if not condition:
        raise AssertionError(description)
    checks.append(description)
    print(f'ok  {description}', flush=True)


def workout():
    launch()
    try:
        find('Monte a sua semana de treino')
    except AssertionError:
        raise SystemExit('The app already has data. Clear it yourself if this emulator holds nothing you need:\n'
                         f'  adb -s {SERIAL} shell pm clear {APP}')
    picture('welcome')

    tap('Exercícios')
    type_text('Buscar exercício', 'desenvolvimento maquina')
    shell('input', 'keyevent', 'KEYCODE_BACK')
    tap(EXERCISE)
    checks.append('Search finds a word typed without its accent')
    tap('Começar treino com ele')
    type_text('Carga em kg, série 1', '12,5')
    picture('typing')
    check(session()['sets'][0]['weight'] == '12,5', 'A typed number is on disk at once')
    type_text('Repetições, série 1', '8')
    shell('input', 'keyevent', 'KEYCODE_BACK')
    tap('Concluir série 1')
    find('Descanso')
    until = session()['restUntil']
    check(session()['sets'][0]['done'] and until, 'A completed set starts the rest')
    picture('rest')

    shell('am', 'force-stop', APP)
    launch()
    tap('Continuar')
    find('Descanso')
    check(session()['restUntil'] == until, 'The workout and its rest survive a killed process')

    while session()['restUntil'] - time.time() * 1000 > 20_000:
        tap('Tirar 15 segundos')
    shell('input', 'keyevent', 'KEYCODE_HOME')
    time.sleep(2)
    ends = session()['restUntil'] / 1000
    while time.time() < ends + 3:
        time.sleep(0.5)
    check('Descanso terminado' in shell('dumpsys', 'notification', '--noredact'), 'The end of the rest is announced in the background')
    picture('announced')

    launch()
    for scale in ('1.3', '2.0'):
        shell('settings', 'put', 'system', 'font_scale', scale)
        find('Finalizar')
        picture(f'workout-font-{scale}')
    shell('settings', 'put', 'system', 'font_scale', '1.0')
    check(session()['sets'][0]['done'], 'The set survives a change of font size')

    tap('Finalizar')
    find('O que vai para o histórico')
    check(not stored('workspace')['workouts'], 'Nothing is in the history before saving')
    picture('finish')
    tap('Salvar treino')
    find('Treino salvo')
    workouts = stored('workspace')['workouts']
    check([len(done['sets']) for done in workouts] == [1], 'Only the completed set is in the history')
    check(workouts[0]['sets'][0]['weight'] == 12.5, 'Its load is exact')
    picture('saved')


def main():
    if shell('getprop', 'ro.boot.qemu.avd_name') != 'onepunch-qa':
        raise SystemExit('This is not the onepunch-qa emulator. Nothing was touched.')
    OUT.mkdir(parents=True, exist_ok=True)
    shell('wm', 'size', '720x1280')
    shell('wm', 'density', '320')
    shell('settings', 'put', 'system', 'font_scale', '1.0')
    android = shell('getprop', 'ro.build.version.release')
    if int(android.split('.')[0]) >= 13:
        shell('pm', 'grant', APP, 'android.permission.POST_NOTIFICATIONS')
    try:
        workout()
    except Exception:
        picture('failure')
        raise
    (OUT / 'report.json').write_text(json.dumps({
        'avd': 'onepunch-qa', 'android': android,
        'apk_sha256': hashlib.sha256(APK.read_bytes()).hexdigest(), 'checks': checks,
    }, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    print(f'{len(checks)} emulator checks passed.')


if __name__ == '__main__':
    main()

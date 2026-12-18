"""Build a release, or verify the installed launcher against the demo emulators."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
WINDOWS = sys.platform == 'win32'
GRADLE = [str(ROOT / ('gradlew.bat' if WINDOWS else 'gradlew')), '--console=plain',
          '--max-workers=2', '-PcomposeTargets=true']


def package():
    # Public Firebase web client configuration; no service-account or Android credentials.
    url = 'https://device-streaming-ded679cd.web.app/__/firebase/init.json'
    with urllib.request.urlopen(url, timeout=30) as response:
        config = json.load(response)
        if (response.url != url or config['projectId'] != 'device-streaming-ded679cd'
                or not re.fullmatch(r'AIza[\w-]{35}', config['apiKey'])):
            raise RuntimeError('Unexpected Firebase project')
    target = 'Msi' if WINDOWS else 'Deb'
    subprocess.run(GRADLE + [f':shared-ui:package{target}'], cwd=ROOT, check=True,
                   env=dict(os.environ, EMENU_FIREBASE_WEB_KEY=config['apiKey']))


def window_titles():
    if not WINDOWS:
        return subprocess.check_output(['xwininfo', '-root', '-tree'], encoding='utf8')
    return subprocess.check_output(['powershell', '-NoProfile', '-Command',
                                    '(Get-Process).MainWindowTitle'], encoding='utf8', errors='replace')


def verify():
    if (os.environ.get('GCLOUD_PROJECT') != 'demo-menu-kiosk' or
            os.environ.get('FIREBASE_AUTH_EMULATOR_HOST') != '127.0.0.1:9099' or
            os.environ.get('FIREBASE_DATABASE_EMULATOR_HOST') != '127.0.0.1:9000'):
        raise RuntimeError('Run only inside the local Firebase emulator suite')
    exe = Path(os.environ['EMENU_TEST_EXE']).resolve(strict=True)
    # A new profile must register once and refresh that same UID after restart.
    endpoint = 'http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/projects/demo-menu-kiosk/accounts:batchGet'
    def accounts():
        with urllib.request.urlopen(urllib.request.Request(endpoint, headers={'Authorization': 'Bearer owner'}), timeout=5) as r:
            return {user['localId'] for user in json.load(r).get('users', [])}
    def seed(path, data):
        url = f'http://127.0.0.1:9000/{path}.json?ns=demo-menu-kiosk-default-rtdb'
        req = urllib.request.Request(url, method='PUT', data=json.dumps(data).encode(),
                                     headers={'Authorization': 'Bearer owner', 'Content-Type': 'application/json'})
        with urllib.request.urlopen(req, timeout=5) as response:
            assert response.status == 200

    def await_window(title):
        deadline = time.monotonic() + 60
        while f'E-Menu [LOCAL] - {title}' not in window_titles():
            if proc.poll() is not None or time.monotonic() >= deadline:
                raise RuntimeError(f'Installed app failed to reach {title}')
            time.sleep(0.5)

    before = accounts()
    with tempfile.TemporaryDirectory(prefix='e-menu-smoke-') as profile:
        for launch in (1, 2):
            proc = subprocess.Popen([exe, '--local-emulators'], env=dict(os.environ, EMENU_TEST_PROFILE=profile))
            try:
                await_window('Register device')
                current = accounts() - before
                if len(current) != 1 or (launch == 2 and current != first):
                    raise RuntimeError('Device identity did not survive restart')
                first = current
                print(f'Installed launcher passed registration check {launch}', flush=True)
                if launch == 2:
                    uid, = current
                    seed('company-demo/branches/branch-test', {
                        'kiosks': {uid: {'isActive': True}},
                        'categories': {'Drinks': {'tea': {'name': 'Tea', 'price': 90}}},
                    })
                    seed(f'kioskEnrollments/{uid}', {'companyId': 'company-demo', 'branchId': 'branch-test', 'isActive': True})
                    await_window('Menu')
                    seed(f'kioskEnrollments/{uid}/isActive', False)
                    await_window('Register device')
                    print('Installed launcher honored enrollment and revocation', flush=True)
            finally:
                if proc.poll() is None:
                    proc.terminate()
                proc.wait(timeout=15)
    subprocess.run(GRADLE + [':shared-ui:desktopTest', '--rerun', '--tests', '*DesktopEmulatorTest'],
                   cwd=ROOT, check=True, env=dict(os.environ, EMENU_LOCAL_TEST='1'))


if __name__ == '__main__':
    {'package': package, 'verify': verify}[sys.argv[1]]()

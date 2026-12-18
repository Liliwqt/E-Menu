"""Build a release, or verify the installed launcher against the demo emulators."""
import ctypes
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import threading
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
    if not WINDOWS:
        add_webkit_dependency()


def add_webkit_dependency():
    # jpackage cannot discover a library loaded with JNA from ELF dependencies.
    directory = ROOT / 'shared-ui/build/compose/binaries/main/deb'
    packages = list(directory.glob('*.deb'))
    if len(packages) != 1:
        raise RuntimeError('Expected one native Debian package')
    package, = packages
    with tempfile.TemporaryDirectory(prefix='e-menu-deb-control-', dir=directory) as tmp:
        tree = Path(tmp, 'contents')
        subprocess.run(['dpkg-deb', '--raw-extract', str(package), str(tree)], check=True)
        control = tree / 'DEBIAN/control'
        text = control.read_text(encoding='utf-8')
        dependency = 'libwebkit2gtk-4.1-0'
        if dependency not in text:
            match = re.findall(r'^Depends: [^\n]+', text, re.MULTILINE)
            if len(match) != 1:
                raise RuntimeError('Could not identify Depends in generated Debian metadata')
            text = text.replace(match[0], f'{match[0]}, {dependency}', 1)
            control.write_text(text, encoding='utf-8')
        staged = str(Path(tmp, package.name))
        subprocess.run(['dpkg-deb', '--root-owner-group', '--build', str(tree), staged], check=True)
        os.replace(staged, package)


def window_titles():
    if not WINDOWS:
        return subprocess.check_output(['xwininfo', '-root', '-tree'], encoding='utf8')
    return subprocess.check_output(['powershell', '-NoProfile', '-Command',
                                    '(Get-Process).MainWindowTitle'], encoding='utf8', errors='replace')


def gtk_enter_key():
    """Send a real keyboard event only to the fixture's GTK window on the isolated X display."""
    match = re.search(r'^\s*(0x[0-9a-f]+) "E-Menu \[LOCAL\] - Web app"', window_titles(), re.MULTILINE)
    if not match:
        raise RuntimeError('Could not find the local portal window')
    x11, xtest = ctypes.CDLL('libX11.so.6'), ctypes.CDLL('libXtst.so.6')
    ptr, word, integer = ctypes.c_void_p, ctypes.c_ulong, ctypes.c_int
    x11.XOpenDisplay.argtypes = [ctypes.c_char_p]
    x11.XOpenDisplay.restype = ptr
    x11.XSetInputFocus.argtypes = [ptr, word, integer, word]
    x11.XKeysymToKeycode.argtypes = [ptr, word]
    x11.XKeysymToKeycode.restype = ctypes.c_ubyte
    x11.XSync.argtypes = [ptr, integer]
    x11.XCloseDisplay.argtypes = [ptr]
    xtest.XTestFakeKeyEvent.argtypes = [ptr, ctypes.c_uint, integer, word]
    display = x11.XOpenDisplay(None)
    if not display:
        raise RuntimeError('Local X display is unavailable')
    try:
        x11.XSetInputFocus(display, int(match.group(1), 16), 2, 0)
        key = x11.XKeysymToKeycode(display, 0xFF0D)  # Return
        x11.XSync(display, 0)
        if not xtest.XTestFakeKeyEvent(display, key, 1, 0) or not xtest.XTestFakeKeyEvent(display, key, 0, 0):
            raise RuntimeError('Failed to send local Enter key')
        x11.XSync(display, 0)
    finally:
        x11.XCloseDisplay(display)


def windows_enter_key(pid):
    """Activate only the installed local fixture window; the standard menu button is second."""
    command = f"""
    $process = Get-Process -Id {int(pid)} -ErrorAction Stop
    if ($process.MainWindowTitle -ne 'E-Menu [LOCAL] - Web app') {{ exit 2 }}
    $shell = New-Object -ComObject WScript.Shell
    if (-not $shell.AppActivate($process.Id)) {{ exit 3 }}
    Start-Sleep -Milliseconds 250
    $shell.SendKeys('{{TAB}}{{TAB}}{{ENTER}}')
    """
    subprocess.run(['powershell', '-NoProfile', '-NonInteractive', '-Command', command], check=True)


class PortalFixture:
    """Loopback only. No browser credentials or production access in installed tests."""
    def __init__(self):
        self.events = []
        self.lock = threading.Lock()
        fixture = self

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                if self.path in ('/', '/home/main-branch'):
                    self.send_response(200)
                    self.send_header('Content-Type', 'text/html; charset=utf-8')
                    self.send_header('Cache-Control', 'no-store')
                    self.end_headers()
                    self.wfile.write(b"""<!doctype html><html><body>
                      <button id="enter" aria-label="Enter device mode" autofocus>Enter device mode</button>
                      <script>
                      const bridge = window.AndroidKiosk;
                      fetch('/proof/' + (bridge ? 'embedded' : 'external'));
                      if (bridge) {
                        history.replaceState(null, '', '/home/main-branch');
                        const enter = document.getElementById('enter');
                        let clicks = 0;
                        enter.addEventListener('click', () => {
                          const first = clicks++ === 0;
                          fetch('/proof/' + (first ? 'wrong-branch' : 'right-branch'));
                          bridge.enterKioskMode('company-demo', first ? 'branch-other' : 'branch-test');
                        });
                        bridge.enterKioskMode('company-demo', 'branch-test');
                        setInterval(() => {
                          if (bridge.getDeviceUid()) fetch('/proof/uid');
                        }, 200);
                        enter.focus();
                      }
                      </script>
                      </body></html>""")
                    return
                if self.path in ('/proof/embedded', '/proof/external', '/proof/uid', '/proof/wrong-branch', '/proof/right-branch'):
                    with fixture.lock:
                        fixture.events.append(self.path.removeprefix('/proof/'))
                    self.send_response(204)
                    self.end_headers()
                    return
                self.send_error(404)

            def log_message(self, *args):
                pass

        self.server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)

    def __enter__(self):
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        return self

    def __exit__(self, *args):
        self.server.shutdown()
        self.server.server_close()

    def seen(self, event, since):
        with self.lock:
            return event in self.events[since:]

    def checkpoint(self):
        with self.lock:
            return len(self.events)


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

    def wait_for(check, message):
        deadline = time.monotonic() + 45
        while not check():
            if proc.poll() is not None or time.monotonic() >= deadline:
                raise RuntimeError(message)
            time.sleep(0.2)

    before = accounts()
    with tempfile.TemporaryDirectory(prefix='e-menu-smoke-') as profile, PortalFixture() as portal:
        for launch in (1, 2):
            marker = portal.checkpoint()
            proc = subprocess.Popen([exe, '--local-emulators'],
                                    env=dict(os.environ, EMENU_TEST_PROFILE=profile,
                                             EMENU_TEST_PORTAL_PORT=str(portal.server.server_port)))
            try:
                await_window('Web app')
                wait_for(lambda: len(accounts() - before) == 1, 'Anonymous device identity was not created')
                current = accounts() - before
                if launch == 2 and current != first:
                    raise RuntimeError('Device identity did not survive restart')
                first = current
                uid, = current
                if WINDOWS:
                    wait_for(lambda: portal.seen('external', marker), 'Default browser did not open the local portal first')
                else:
                    wait_for(lambda: portal.seen('embedded', marker), 'Portal did not load with its document-start bridge')
                    wait_for(lambda: portal.seen('uid', marker), 'Embedded portal did not receive the isolated device ID')
                if 'E-Menu [LOCAL] - Menu' in window_titles():
                    raise RuntimeError('Launcher entered native mode without a deliberate request')
                print(f'Installed launcher opened web first and preserved device identity on launch {launch}', flush=True)
                if launch == 1:
                    seed('company-demo/branches/branch-test', {
                        'kiosks': {uid: {'isActive': True}},
                        'categories': {'Drinks': {'tea': {'name': 'Tea', 'price': 90}}},
                    })
                    seed(f'kioskEnrollments/{uid}', {'companyId': 'company-demo', 'branchId': 'branch-test', 'isActive': True})
                else:
                    # Enrollment is already active, but only a deliberate action may open menu mode.
                    time.sleep(5)
                    await_window('Web app')
                    if 'E-Menu [LOCAL] - Menu' in window_titles():
                        raise RuntimeError('An enrolled launcher opened native mode without an action')
                    if WINDOWS:
                        windows_enter_key(proc.pid)
                    else:
                        gtk_enter_key()
                        wait_for(lambda: portal.seen('wrong-branch', marker), 'Fixture did not receive the first real action')
                        time.sleep(2)
                        if 'E-Menu [LOCAL] - Menu' in window_titles():
                            raise RuntimeError('Portal entered an unrelated branch')
                        gtk_enter_key()
                        wait_for(lambda: portal.seen('right-branch', marker), 'Fixture did not receive the second real action')
                    await_window('Menu')
                    before_revoke = portal.checkpoint()
                    seed(f'kioskEnrollments/{uid}/isActive', False)
                    await_window('Web app')
                    if not WINDOWS:
                        wait_for(lambda: portal.seen('embedded', before_revoke),
                                 'Revocation did not return to the embedded portal')
                    print('Installed launcher required an explicit action and respected enrollment and revocation', flush=True)
            finally:
                if proc.poll() is None:
                    proc.terminate()
                proc.wait(timeout=15)
    subprocess.run(GRADLE + [':shared-ui:desktopTest', '--rerun', '--tests', '*DesktopEmulatorTest'],
                   cwd=ROOT, check=True, env=dict(os.environ, EMENU_LOCAL_TEST='1'))


if __name__ == '__main__':
    {'package': package, 'verify': verify}[sys.argv[1]]()

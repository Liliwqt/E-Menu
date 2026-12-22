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
        package_webkit()


def install_webkit_profile(tree):
    # Ubuntu restricts user namespaces even for otherwise unconfined processes.
    # WebKit needs them to start bubblewrap. Never change the system-wide setting.
    launcher = tree / 'opt/e-menu/bin/E-Menu'
    if not launcher.is_file() or launcher.is_symlink() or launcher.stat().st_mode & 0o022:
        raise RuntimeError('Expected a package-owned launcher at the AppArmor attachment path')
    source = Path(__file__).with_name('opt.e-menu.bin.E-Menu')
    profile = tree / 'etc/apparmor.d' / source.name
    profile.parent.mkdir(parents=True, exist_ok=True)
    profile.write_bytes(source.read_bytes())
    profile.chmod(0o644)
    # Let dpkg remove the packaged policy on uninstall; local overrides live separately.
    hooks = {
        'postinst': '''if [ "$1" = configure ] && [ -x /lib/apparmor/profile-load ]; then
    /lib/apparmor/profile-load opt.e-menu.bin.E-Menu
fi''',
        'prerm': '''if [ "$1" = remove ] && [ -x /sbin/apparmor_parser ] && [ -d /sys/kernel/security/apparmor ]; then
    /sbin/apparmor_parser -R /etc/apparmor.d/opt.e-menu.bin.E-Menu || echo 'Could not unload E-Menu profile' >&2
fi''',
    }
    for name, hook in hooks.items():
        path = tree / 'DEBIAN' / name
        script = path.read_text(encoding='utf-8').rstrip()
        if not script.endswith('\nexit 0'):
            raise RuntimeError(f'Unexpected jpackage {name} script')
        if hook not in script:
            path.write_text(script.removesuffix('exit 0') + hook + '\nexit 0\n', encoding='utf-8')
        subprocess.run(['sh', '-n', path], check=True)


def package_webkit():
    # jpackage cannot discover a library loaded with JNA from ELF dependencies.
    directory = ROOT / 'shared-ui/build/compose/binaries/main/deb'
    packages = list(directory.glob('*.deb'))
    if len(packages) != 1:
        raise RuntimeError('Expected one native Debian package')
    package, = packages
    with tempfile.TemporaryDirectory(prefix='e-menu-deb-control-', dir=directory) as tmp:
        tree = Path(tmp, 'contents')
        subprocess.run(['dpkg-deb', '--raw-extract', str(package), str(tree)], check=True)
        install_webkit_profile(tree)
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


def x11_tree(*selector):
    # A dialog can disappear between QueryTree and GetGeometry. Never treat a
    # partial snapshot as proof that the dialog closed or menu entry was denied.
    deadline = time.monotonic() + 2
    while True:
        snapshot = subprocess.run(['xwininfo', *selector, '-tree'], capture_output=True, encoding='utf8')
        if not snapshot.returncode:
            return snapshot.stdout
        if time.monotonic() >= deadline or not re.search(r'X Error: (3: Bad Window|9: Bad Drawable)', snapshot.stderr):
            raise RuntimeError(f'Could not inspect X11 windows: {snapshot.stderr.strip()}')
        time.sleep(0.05)


def window_titles():
    if not WINDOWS:
        return x11_tree('-root')
    return subprocess.check_output(['powershell', '-NoProfile', '-Command',
                                    '(Get-Process).MainWindowTitle'], encoding='utf8', errors='replace')


def linux_key(title, key=0xFF0D, modifiers=()):
    """Send a real keyboard event only to the named local fixture window."""
    label = re.escape(f'E-Menu [LOCAL] - {title}')
    match = re.search(r'^\s*(0x[0-9a-f]+) "' + label + r'"', window_titles(), re.MULTILINE)
    if not match:
        raise RuntimeError(f'Could not find local fixture window: {title}')
    target = int(match.group(1), 16)
    if title == 'Menu':
        # Without a window manager, focusing the outer AWT frame does not deliver
        # key events to Swing. Only use the keyboard proxy of this fixture frame.
        deadline = time.monotonic() + 10
        while True:
            tree = x11_tree('-id', match.group(1))
            proxy = re.search(r'^\s*(0x[0-9a-f]+) "FocusProxy":', tree, re.MULTILINE)
            if proxy:
                info = subprocess.check_output(['xwininfo', '-id', proxy.group(1)], encoding='utf8')
                if 'Map State: IsViewable' in info:
                    target = int(proxy.group(1), 16)
                    break
            if time.monotonic() >= deadline:
                raise RuntimeError(f'Local menu keyboard receiver not visible: {tree[:1500]}')
            time.sleep(0.05)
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
        x11.XSetInputFocus(display, target, 2, 0)
        keys = [x11.XKeysymToKeycode(display, symbol) for symbol in (*modifiers, key)]
        x11.XSync(display, 0)
        if title == 'Menu':
            # The frame maps before Swing finishes installing its accelerators.
            # Allow that first layout, then send the same single user gesture.
            time.sleep(1)
            print('Sending Return to web app to the mapped AWT keyboard receiver', flush=True)
        for code in keys:
            if not code or not xtest.XTestFakeKeyEvent(display, code, 1, 0):
                raise RuntimeError('Failed to send local key press')
        for code in reversed(keys):
            if not xtest.XTestFakeKeyEvent(display, code, 0, 0):
                raise RuntimeError('Failed to send local key release')
        x11.XSync(display, 0)
    finally:
        x11.XCloseDisplay(display)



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
                    with fixture.lock:
                        wrong_first = 'wrong-branch' not in fixture.events
                    page = """<!doctype html><html><body>
                      <button id="sign-in" autofocus>Sign in (local test)</button>
                      <button id="choose" hidden aria-label="Enter device mode">Enter device mode</button>
                      <section aria-labelledby="kr-title" id="register" hidden>
                        <h2 id="kr-title">Register this device (local test)</h2>
                        <form><button type="submit" id="submit">Register &amp; enter device</button></form>
                      </section>
                      <script>
                      const bridge = window.AndroidKiosk;
                      const note = (event) => fetch('/proof/' + event);
                      note(bridge ? 'embedded' : 'external');
                      if (bridge) {
                        note(document.cookie.includes('staff_fixture=1') ||
                            localStorage.getItem('staff-fixture') ? 'retained-staff-session' : 'signed-out');
                        note(window.webkit?.messageHandlers?.emenu ? 'page-handler-visible' : 'page-handler-hidden');
                        const signIn = document.getElementById('sign-in');
                        const choose = document.getElementById('choose');
                        const register = document.getElementById('register');
                        let wrong = WRONG_FIRST;
                        signIn.addEventListener('click', () => {
                          document.cookie = 'staff_fixture=1; Path=/; SameSite=Lax';
                          localStorage.setItem('staff-fixture', '1');
                          history.replaceState(null, '', '/home/main-branch');
                          signIn.hidden = true;
                          choose.hidden = false;
                          choose.focus();
                          note(document.cookie.includes('staff_fixture=1') &&
                              localStorage.getItem('staff-fixture') === '1' ? 'signed-in-fixture' : 'storage-failed');
                          // There must be no handoff from this routine page event.
                          bridge.enterKioskMode('company-demo', 'branch-test');
                        });
                        choose.addEventListener('click', () => {
                          choose.hidden = true;
                          register.hidden = false;
                          document.getElementById('submit').focus();
                          note('registration-form');
                        });
                        register.querySelector('form').addEventListener('submit', (event) => {
                          event.preventDefault();
                          const branch = wrong ? 'branch-other' : 'branch-test';
                          note(wrong ? 'wrong-branch' : 'right-branch');
                          wrong = false;
                          register.hidden = true;
                          choose.hidden = false;
                          choose.focus();
                          bridge.enterKioskMode('company-demo', branch);
                        });
                        const timer = setInterval(() => {
                          const uid = bridge.getDeviceUid();
                          if (uid) {
                            clearInterval(timer);
                            note('uid/' + encodeURIComponent(uid));
                          }
                        }, 100);
                      }
                      </script>
                      </body></html>""".replace('WRONG_FIRST', str(wrong_first).lower())
                    self.wfile.write(page.encode())
                    return
                event = self.path.removeprefix('/proof/')
                known = ('embedded', 'external', 'signed-out', 'retained-staff-session', 'signed-in-fixture',
                         'storage-failed', 'page-handler-visible', 'page-handler-hidden', 'registration-form',
                         'wrong-branch', 'right-branch')
                if self.path.startswith('/proof/') and (event in known or re.fullmatch(r'uid/[A-Za-z0-9_-]{1,128}', event)):
                    with fixture.lock:
                        fixture.events.append(event)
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

    def check_sign_in_fixture(portal, marker, uid):
        wait_for(lambda: portal.seen('embedded', marker), 'Portal did not have its bridge at document start')
        wait_for(lambda: portal.seen('signed-out', marker), 'Embedded portal was not signed out')
        wait_for(lambda: portal.seen(f'uid/{uid}', marker), 'Embedded portal did not receive the same isolated Device ID')
        if portal.seen('retained-staff-session', marker) or portal.seen('page-handler-visible', marker):
            raise RuntimeError('WebView retained staff state or exposed its native handler to the page')
        linux_key('Web app')
        wait_for(lambda: portal.seen('signed-in-fixture', marker), 'Disposable portal sign-in/storage fixture failed')
        if 'E-Menu [LOCAL] - Confirm menu mode' in window_titles() or 'E-Menu [LOCAL] - Menu' in window_titles():
            raise RuntimeError('Sign-in alone initiated menu entry')

    def portal_request(portal, branch_event):
        marker = portal.checkpoint()
        linux_key('Web app')
        wait_for(lambda: portal.seen('registration-form', marker), 'Portal registration form did not open')
        linux_key('Web app')
        wait_for(lambda: portal.seen(branch_event, marker), 'Portal did not receive the genuine form submission')

    def enter_from_portal(portal):
        portal_request(portal, 'right-branch')
        await_window('Confirm menu mode')
        if 'E-Menu [LOCAL] - Menu' in window_titles():
            raise RuntimeError('Portal request switched to menu before native confirmation')
        linux_key('Confirm menu mode', ord('e'), (0xFFE9,))   # Alt+E: native accept mnemonic.
        await_window('Menu')

    before = accounts()
    with tempfile.TemporaryDirectory(prefix='e-menu-smoke-') as profile, PortalFixture() as portal:
        for launch in (1, 2):
            marker = portal.checkpoint()
            proc = subprocess.Popen([exe, '--local-emulators'],
                                    env=dict(os.environ, EMENU_TEST_PROFILE=profile,
                                             EMENU_TEST_PORTAL_PORT=str(portal.server.server_port)))
            try:
                if not WINDOWS:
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
                    check_sign_in_fixture(portal, marker, uid)
                if 'E-Menu [LOCAL] - Menu' in window_titles():
                    raise RuntimeError('Launcher entered native mode without a deliberate request')
                print(f'Installed launcher opened web first and preserved Device ID on launch {launch}', flush=True)
                if launch == 1:
                    seed('company-demo/branches/branch-test', {
                        'kiosks': {uid: {'isActive': True}},
                        'categories': {'Drinks': {'tea': {'name': 'Tea', 'price': 90}}},
                    })
                    seed(f'kioskEnrollments/{uid}', {'companyId': 'company-demo', 'branchId': 'branch-test', 'isActive': True})
                else:
                    if WINDOWS:
                        # The installed Server smoke is browser-first + identity, not a client certification.
                        # The Compose and desktop emulator suite exercise menu entry and revocation without OS key injection.
                        seed(f'kioskEnrollments/{uid}/isActive', False)
                        print('Windows Server installer opened the browser twice without automatic menu entry', flush=True)
                    else:
                        portal_request(portal, 'wrong-branch')
                        time.sleep(2)
                        if 'E-Menu [LOCAL] - Confirm menu mode' in window_titles() or 'E-Menu [LOCAL] - Menu' in window_titles():
                            raise RuntimeError('An unrelated branch got a native menu confirmation')
                        portal_request(portal, 'right-branch')
                        await_window('Confirm menu mode')
                        if 'E-Menu [LOCAL] - Menu' in window_titles():
                            raise RuntimeError('Portal skipped native approval')
                        linux_key('Confirm menu mode', 0xFF1B)  # Escape: decline the actual native dialog.
                        wait_for(lambda: 'E-Menu [LOCAL] - Confirm menu mode' not in window_titles(),
                                 'Native decline did not close the confirmation')
                        if 'E-Menu [LOCAL] - Menu' in window_titles():
                            raise RuntimeError('Declining still allowed menu mode')

                        # Simulate a legitimate manager revocation after the prompt was displayed.
                        # An earlier positive enrollment check cannot authorize the final transition.
                        portal_request(portal, 'right-branch')
                        await_window('Confirm menu mode')
                        seed(f'kioskEnrollments/{uid}/isActive', False)
                        linux_key('Confirm menu mode', ord('e'), (0xFFE9,))
                        wait_for(lambda: 'E-Menu [LOCAL] - Confirm menu mode' not in window_titles(),
                                 'Native confirmation did not close')
                        time.sleep(3)
                        if 'E-Menu [LOCAL] - Menu' in window_titles():
                            raise RuntimeError('Approval did not recheck authorization after revocation')
                        seed(f'kioskEnrollments/{uid}/isActive', True)
                        enter_from_portal(portal)

                        returned = portal.checkpoint()
                        linux_key('Menu', ord('b'), (0xFFE3, 0xFFE1))  # Ctrl+Shift+B: Return to web app.
                        await_window('Web app')
                        check_sign_in_fixture(portal, returned, uid)
                        enter_from_portal(portal)

                        before_revoke = portal.checkpoint()
                        seed(f'kioskEnrollments/{uid}/isActive', False)
                        await_window('Web app')
                        wait_for(lambda: portal.seen('signed-out', before_revoke) and portal.seen(f'uid/{uid}', before_revoke),
                                 'Revocation did not return to a signed-out portal with the same Device ID')
                        print('Installed Ubuntu enforced approval and revocation and reopened with no staff session', flush=True)
            finally:
                if proc.poll() is None:
                    proc.terminate()
                proc.wait(timeout=15)
    subprocess.run(GRADLE + [':shared-ui:desktopTest', '--rerun', '--tests', '*DesktopEmulatorTest'],
                   cwd=ROOT, check=True, env=dict(os.environ, EMENU_LOCAL_TEST='1'))


if __name__ == '__main__':
    {'package': package, 'verify': verify}[sys.argv[1]]()

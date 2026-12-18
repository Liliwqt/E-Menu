"""Validate the installed Debian menu entry and pass its launcher to the smoke test."""
from configparser import ConfigParser
import os
from pathlib import Path
import re
import subprocess


def installed_launcher(files, data_dirs):
    launchers = [p for p in files if p.parent.name == 'bin' and p.name.casefold() == 'e-menu']
    if len(launchers) != 1:
        raise RuntimeError(f'Expected one e-menu package launcher; found {launchers}')
    launcher, = launchers
    if not launcher.is_file() or not os.access(launcher, os.X_OK) or launcher.resolve() not in files:
        raise RuntimeError(f'Not an executable owned by the e-menu package: {launcher}')

    # jpackage ships the entry under /opt; the package list can ALSO include
    # the JRE's legal/java.desktop directory. Only regular files supply desktop IDs.
    desktop_ids = {p.name for p in files if p.suffix == '.desktop' and p.is_file()}
    print(f'Packaged desktop IDs: {sorted(desktop_ids)}')
    seen = set()
    matches = []
    for base in data_dirs:  # The first registered entry with an ID shadows later copies.
        directory = base / 'applications'
        print(f'Checking registered desktop entries in {directory}:')
        entries = [p for p in sorted(directory.glob('*.desktop'))
                   if p.name in desktop_ids or 'e-menu' in p.name.casefold()]
        if not entries:
            print('  (none for E-Menu)')
        for path in entries:
            config = ConfigParser(interpolation=None, delimiters=('=',))
            config.optionxform = str  # Desktop Entry keys are case-sensitive.
            with path.open(encoding='utf-8') as stream:
                config.read_file(stream)
            entry = config['Desktop Entry']
            command = entry.get('Exec', '')
            print(f'  {path}: Exec={command}' + (' (shadowed)' if path.name in seen else ''))
            if path.name not in seen and path.name in desktop_ids:
                # Match only the direct package executable; no shell or arbitrary flags.
                exe = re.escape(str(launcher))
                if (entry.get('Type') == 'Application' and entry.get('Name')
                        and not entry.getboolean('Hidden', fallback=False)
                        and not entry.getboolean('NoDisplay', fallback=False)
                        and re.fullmatch(fr'(?:{exe}|"{exe}")(?:[ \t]+%[fFuU])?', command)):
                    matches.append(path)
            seen.add(path.name)
    if len(matches) != 1:
        raise RuntimeError(f'Expected one visible registered desktop entry for {launcher}; found {matches}')
    print(f'Using {matches[0]} -> {launcher}', flush=True)
    return launcher


if __name__ == '__main__':
    listing = subprocess.check_output(['dpkg', '-L', 'e-menu'], text=True)
    print(f'dpkg -L e-menu:\n{listing}', flush=True)
    files = {Path(line) for line in listing.splitlines()}
    dirs = os.environ.get('XDG_DATA_DIRS') or '/usr/local/share:/usr/share'
    exe = installed_launcher(files, [Path(d) for d in dirs.split(':') if Path(d).is_absolute()])
    with open(os.environ['GITHUB_ENV'], 'a', encoding='utf-8') as output:
        output.write(f'EMENU_TEST_EXE={exe}\n')

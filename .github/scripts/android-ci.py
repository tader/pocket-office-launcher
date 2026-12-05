#!/usr/bin/env python3
"""Prepare pinned sibling sources, build a component, and collect release assets."""
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

WORKSPACE = Path(os.environ.get('GITHUB_WORKSPACE', Path.cwd())).resolve()
REPOSITORY = os.environ['COMPONENT_REPOSITORY']
if not re.fullmatch(r'tader/pocket-office-[a-z]+', REPOSITORY):
    raise SystemExit('Unexpected component repository')
SOURCE = WORKSPACE / 'src' / REPOSITORY.split('/')[1]
DIST = WORKSPACE / 'dist'
MODULES = {'toolkit', 'bridge', 'agenda', 'browser', 'chat', 'email', 'memo', 'mines', 'sheet', 'ssh', 'suite', 'system', 'word', 'freecell'}


def run(*args, cwd=SOURCE, **kwargs):
    return subprocess.run(list(args), cwd=cwd, check=True, **kwargs)


def revision(path):
    return subprocess.check_output(['git', '-C', str(path), 'rev-parse', 'HEAD'], text=True).strip()


def prepare():
    expected = os.environ.get('EXPECTED_SHA', '')
    if expected and (not re.fullmatch(r'[0-9a-f]{40}', expected) or revision(SOURCE) != expected):
        raise SystemExit('Dispatched revision mismatch')
    lock = json.loads((SOURCE / '.github/components.json').read_text())
    settings = (SOURCE / 'android/settings.gradle.kts').read_text()
    required = set(re.findall(r'\.\./\.\./(pocket-office-[a-z]+)/android/', settings))
    if REPOSITORY.endswith('-launcher'):
        required.add('pocket-office-server')
    resolved = {REPOSITORY: revision(SOURCE)}
    for name in sorted(required):
        sha = lock[name]
        if not re.fullmatch(r'[0-9a-f]{40}', sha):
            raise SystemExit('Dependencies must be pinned to commit SHAs')
        destination = SOURCE.parent / name
        if destination.exists():
            raise SystemExit('Refusing to overwrite an existing dependency checkout')
        destination.mkdir()
        run('git', 'init', '--quiet', cwd=destination)
        run('git', 'remote', 'add', 'origin', f'https://github.com/tader/{name}.git', cwd=destination)
        run('git', 'fetch', '--quiet', '--depth=1', 'origin', sha, cwd=destination)
        run('git', '-c', 'core.hooksPath=/dev/null', 'checkout', '--quiet', '--detach', 'FETCH_HEAD', cwd=destination)
        resolved['tader/' + name] = revision(destination)
        if resolved['tader/' + name] != sha:
            raise SystemExit('Dependency revision mismatch')
    DIST.mkdir(exist_ok=True)
    (DIST / 'build-manifest.json').write_text(json.dumps(resolved, indent=2, sort_keys=True) + '\n')
    native = 'pocket-office-core' in required or REPOSITORY.endswith('-core')
    with open(os.environ['GITHUB_OUTPUT'], 'a') as output:
        output.write(f'native_required={str(native).lower()}\n')


def build():
    module = os.environ['COMPONENT_MODULE']
    if module not in MODULES:
        raise SystemExit('Unexpected Android module')
    publish = os.environ.get('PUBLISH') == 'true'
    version = (SOURCE / 'VERSION').read_text().strip()
    if not re.fullmatch(r'\d+\.\d+\.\d+(?:-[a-zA-Z0-9.-]+)?', version):
        raise SystemExit('Invalid VERSION')
    if publish and os.environ['SOURCE_REF'] != 'v' + version:
        raise SystemExit('Release tag must match VERSION')
    flavor = 'Release' if publish else 'Debug'
    tasks = [f':{module}:testDebugUnitTest', f':{module}:assemble{flavor}']
    manifest = json.loads((DIST / 'build-manifest.json').read_text())
    if 'tader/pocket-office-core' in manifest and module != 'bridge':
        tasks.append(f':bridge:assemble{flavor}')
    if module == 'freecell':
        tasks.append(f':play:assemble{flavor}')
    if module == 'toolkit':
        tasks.append(':example:assembleDebug')
    if module == 'suite' and not publish:
        tasks.append(':suite:assembleDebugAndroidTest')
    if module == 'bridge':
        run('cargo', 'test', '--locked', '--manifest-path', 'native/core/Cargo.toml')
        if publish:
            run('cargo', 'package', '--locked', '--manifest-path', 'native/core/Cargo.toml')
    if module == 'suite':
        run('cargo', 'test', '--locked', '--manifest-path', 'tests/agenda-location/Cargo.toml')
    env = os.environ.copy()
    with tempfile.TemporaryDirectory(prefix='android-signing-') as private:
        names = ['ANDROID_KEYSTORE_BASE64', 'ANDROID_KEYSTORE_PASSWORD', 'ANDROID_KEY_ALIAS', 'ANDROID_KEY_PASSWORD']
        configured = [bool(env.get(name)) for name in names]
        if publish and module in ('suite', 'freecell'):
            if any(configured) and not all(configured):
                raise SystemExit('Configure all four Android signing secrets, or none')
            if all(configured):
                keystore = Path(private) / 'release.keystore'
                keystore.write_bytes(base64.b64decode(env['ANDROID_KEYSTORE_BASE64'], validate=True))
                keystore.chmod(0o600)
                env['POCKET_SIGNING_STORE'] = str(keystore)
                print('Release signing configured')
            else:
                print('No signing secrets: collecting an explicitly unsigned release APK')
        run_number = env.get('VERSION_CODE', '1')
        offset = env.get('VERSION_CODE_OFFSET', '0')
        if not re.fullmatch(r'[1-9][0-9]*', run_number) or not re.fullmatch(r'[0-9]+', offset):
            raise SystemExit('Invalid Android version code inputs')
        code = str(int(run_number) + int(offset))
        if not 1 <= int(code) <= 2100000000:
            raise SystemExit('Invalid Android version code')
        run('./gradlew', '--no-daemon', '--stacktrace', '--max-workers=2',
            '-Pkotlin.compiler.execution.strategy=in-process',
            f'-PpocketVersionName={version}', f'-PpocketVersionCode={code}',
            *tasks, cwd=SOURCE / 'android', env=env)
    candidates = list((SOURCE / 'android' / module / 'build/outputs').rglob('*.aar'))
    candidates += list((SOURCE / 'android' / module / 'build/outputs').rglob('*.apk'))
    if module == 'toolkit' and not publish:
        candidates += list((SOURCE / 'android/example/build/outputs').rglob('*.apk'))
    if module == 'freecell':
        candidates += list((SOURCE / 'android/play/build/outputs').rglob('*.apk'))
    if module == 'bridge' and publish:
        candidates += list((SOURCE / 'native/core/target/package').glob('*.crate'))
    copied = 0
    for path in candidates:
        if path.suffix == '.aar' and not path.name.endswith('-' + flavor.lower() + '.aar'):
            continue
        if path.suffix == '.apk' and flavor.lower() not in path.parts:
            continue
        shutil.copyfile(path, DIST / (REPOSITORY.split('/')[1] + '-' + path.name))
        copied += 1
    if not copied:
        raise SystemExit('No build artifacts found')
    checksums = [f'{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}'
                 for p in sorted(DIST.iterdir()) if p.is_file() and p.name != 'SHA256SUMS']
    (DIST / 'SHA256SUMS').write_text('\n'.join(checksums) + '\n')


if __name__ == '__main__':
    {'prepare': prepare, 'build': build}[sys.argv[1]]()

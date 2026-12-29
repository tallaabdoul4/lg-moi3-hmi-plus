"""Build an offline MU1940 candidate from the sealed USB99 release and stock dumps."""
import argparse
from copy import copy
from io import BytesIO
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

import mu1940_smartlink

HERE = Path(__file__).resolve().parent
TOOLS = HERE.parents[1]
BUILD = HERE.parent / 'build'
PERFORMANCE = TOOLS / 'hmi-local/overlay/performance'
sys.path.insert(0, str(TOOLS / 'moi3-aa-cluster'))
from patch_navigation_startup import STOCK_1940_SHA, patch


def sha(value):
    return hashlib.sha256(value).hexdigest()


def replace_once(value, old, new):
    if value.count(old) != 1:
        raise ValueError('Native script no longer has the expected anchor: ' + repr(old))
    return value.replace(old, new, 1)

BASE = BUILD / 'usb99-carplay-bulgarian/HMIPlus-1.3-MOI3-1988-1989-USB99-final.zip'
BASE_SHA = '96d96e180ca58432e7dc3cfa76222860a75b75a12333041f2821642c8715d23f'
RELEASE = '20261228-mu1940-smartlink-offline'
RECONNECT_RELEASE = '20261228-mu1940-smartlink-reconnect'
RECONNECT_GUARD_SHA = '2b0e840e08c429f202416f258e5c96932572a5da13252dfb00b0c4b02fd1e080'
FIRMWARE = 'H42.325.78'
SOFTWARE = '1940'
SEQUENCE = 2026122802
HMI = 'HMI+/system/hmi/'
CLUSTER = 'HMI+/system/cluster/'
VARIANTS = 'native-variants/1940/'
APP = '/lge/app_rw/smartlink/androidauto/androidauto'
RECEIVER = '/lge/app_rw/lib64/libreceiver-lib.so'
MAIN = '/vw/hmi/jar/MIBHMI-STD-H42.325.78-bin.jar'
CLASS = 'moi3/performance/HostedTileSkin.class'
CREDITS_CLASS = 'moi3/performance/HmiPlusSettings.class'
SKIN_DIR = 'moi3/performance/factory/' + FIRMWARE
STOCK_HMI = {
    MAIN: 'fc040e9b2466031845dc29e75a0c418cdd6162b3dd9772a8d94d61798cde4f12',
    '/vw/hmi/Resources/skin2/viewhandler.jar': 'ff46dfa3dece8f46f1f2d314ae97d12af546ea9a8f299912f3a14217d5280e3f',
    '/vw/hmi/runHMI.sh': 'de5224417e62301df2b5d9553bb232771247be46410c19cc4d9c3ed9a25f321b',
    '/lib/systemd/system/vw-hmi.service': 'd14b81cee97bae17df1324bab7b577bcd53a5ca1312b30a4302457697b0fd5f3',
}
STOCK_NATIVE = {
    APP: STOCK_1940_SHA,
    RECEIVER: '6988d4a0821e16952980b3646a304ee68247dfbf9938de467e9fae464a05d971',
}


def pinned(path, expected):
    data = path.read_bytes()
    if sha(data) != expected:
        raise ValueError(f'Unexpected SHA-256 for {path}')
    return data


def json_bytes(value):
    return (json.dumps(value, indent=2, sort_keys=True) + '\n').encode()


def stock_native_path(dump, path):
    installed = dump / path.lstrip('/')
    return installed if installed.is_file() else dump / path[len('/lge/app_rw/'):]


def receiver_port(stock_1989, stock_1940, patched_1989):
    """Keep the original MU1940 build bytes wherever USB99 left them intact."""
    if len(stock_1989) != len(stock_1940) or len(patched_1989) < len(stock_1989):
        raise ValueError('Receiver lengths differ from the expected layout')
    deltas = [(offset, old, new) for offset, (old, new) in
              enumerate(zip(stock_1989, stock_1940)) if old != new]
    if len(deltas) != 32 or any(patched_1989[offset] != old for offset, old, _ in deltas):
        raise ValueError('Factory receiver changes overlap the USB99 receiver patch')
    candidate = bytearray(patched_1989)
    for offset, _, new in deltas:
        candidate[offset] = new
    return bytes(candidate)


def native_payload(archive, package, dump, reference):
    app = pinned(stock_native_path(dump, APP), STOCK_NATIVE[APP])
    stock_receiver = pinned(stock_native_path(dump, RECEIVER), STOCK_NATIVE[RECEIVER])
    reference_receiver = pinned(stock_native_path(reference, RECEIVER), package['stock'][RECEIVER])
    app_new = patch(app)
    receiver = receiver_port(reference_receiver, stock_receiver, archive.read(CLUSTER + 'cluster-control.so'))
    boot = archive.read(CLUSTER + 'boot-runtime.sh').decode()
    for key, old, new in (
            ('stock_app', package['stock'][APP], STOCK_NATIVE[APP]),
            ('stock_lib', package['stock'][RECEIVER], STOCK_NATIVE[RECEIVER]),
            ('patched_app', package['native_hashes'][APP], sha(app_new)),
            ('control', package['native_hashes'][RECEIVER], sha(receiver))):
        boot = replace_once(boot, f'{key}={old}\n', f'{key}={new}\n')
    return {'androidauto-nav-startup': app_new, 'cluster-control.so': receiver, 'boot-runtime.sh': boot.encode()}


def compile_class(source, classpath, classes):
    subprocess.run(['javac', '--release', '8', '-encoding', 'UTF-8',
                    '-cp', os.pathsep.join(map(str, classpath)), '-d', str(classes), str(source)], check=True)


def tile_runtime(raw, dump, work):
    classes = work / 'classes'
    source = PERFORMANCE / 'src/moi3/performance'
    base = work / 'base-tile-runtime.jar'
    base.write_bytes(raw)
    classpath = [base, *(dump / path for path in (MAIN[1:], 'lge/hmi/jar/MIBHMI-DSI.jar',
                                                 'vw/hmi/lib/osgi.jar'))]
    for name in ('HostedTileSkin.java', 'HmiPlusSettings.java'):
        compile_class(source / name, classpath, classes)
    overrides = {f'{SKIN_DIR}/skin-{skin}.properties':
                 (PERFORMANCE / 'resources' / SKIN_DIR / f'skin-{skin}.properties').read_bytes()
                 for skin in range(1, 5)}
    overrides[CLASS] = (classes / CLASS).read_bytes()
    overrides[CREDITS_CLASS] = (classes / CREDITS_CLASS).read_bytes()
    data = BytesIO()
    with ZipFile(BytesIO(raw)) as original, ZipFile(data, 'w', ZIP_DEFLATED) as updated:
        retained = {CLASS, CREDITS_CLASS}
        if set(overrides) & set(original.namelist()) != retained:
            raise ValueError('Unexpected base tile runtime skin inventory')
        for item in original.infolist():
            updated.writestr(copy(item), overrides.get(item.filename, original.read(item)))
        for name in sorted(overrides.keys() - retained):
            updated.writestr(ZipInfo(name), overrides[name], compress_type=ZIP_DEFLATED)
    return data.getvalue()


def smartlink_changes(archive, dump, reconnect_guard=None):
    changes = {CLUSTER + 'smartlink-fixes/' + name: raw
               for name, raw in mu1940_smartlink.payload(dump).items()}
    name = CLUSTER + 'boot-register.sh'
    command = 'python -B "$cluster/activate.py" --check'
    register = '/bin/sh "$cluster/smartlink-fixes/boot.sh" register || echo "MU1940 SmartLink registration skipped"'
    startup = [register]
    if reconnect_guard is not None:
        changes[CLUSTER + 'reconnect/mute_guard.py'] = pinned(reconnect_guard, RECONNECT_GUARD_SHA)
        changes[CLUSTER + 'reconnect-start.sh'] = (HERE / 'reconnect_start.sh').read_bytes().replace(b'\r\n', b'\n')
        startup.insert(0, '( /bin/sh "$cluster/reconnect-start.sh" ) >/dev/null 2>&1 &')
    changes[name] = replace_once(archive.read(name).decode(), command, '\n'.join(startup + [command])).encode()
    inventory = {line.split()[1]: line.split()[0]
                 for line in archive.read(CLUSTER + 'SHA256SUMS').decode().splitlines()}
    inventory.update((path[len(CLUSTER):], sha(raw)) for path, raw in changes.items())
    changes[CLUSTER + 'SHA256SUMS'] = ''.join(
        digest + '  ' + path + '\n' for path, digest in sorted(inventory.items())).encode('ascii')
    return changes


def simulator(archive, manifest, runtime, work):
    entries = {}
    classpath = []
    for module in manifest['modules']:
        relative = module['jar']
        jar = work / Path(relative).name
        jar.write_bytes(runtime if module['id'] == 'tile-runtime' else archive.read(HMI + relative))
        classpath.append(jar)
        with ZipFile(jar) as source:
            for name in source.namelist():
                if not name.endswith('/') and name != 'META-INF/MANIFEST.MF':
                    value = source.read(name)
                    if name in entries and entries[name] != value:
                        raise ValueError('Conflicting simulator resource: ' + name)
                    entries[name] = value
    source = work / 'Entry.java'
    calls = '\n'.join('        ' + module['entry'] + '.tick();' for module in manifest['modules'])
    source.write_text('package moi3.production.simulator;\npublic final class Entry {\n'
                      '    public static void tick() throws Exception {\n' + calls + '\n    }\n}\n')
    compile_class(source, classpath, work / 'classes')
    name = 'moi3/production/simulator/Entry'
    entries[name + '.class'] = (work / 'classes' / (name + '.class')).read_bytes()
    with ZipFile(work / 'mu1940-simulator.jar', 'w', ZIP_DEFLATED) as result:
        result.writestr('META-INF/MANIFEST.MF',
                        'Manifest-Version: 1.0\r\nMoi3-Extension-Class: ' + name.replace('/', '.') + '\r\n\r\n')
        for path, data in sorted(entries.items()):
            result.writestr(path, data)


def build(dump, reference, base, out, reconnect_guard=None):
    pinned(base, BASE_SHA)
    for path, digest in STOCK_HMI.items():
        pinned(dump / path.lstrip('/'), digest)
    out.mkdir(parents=True, exist_ok=True)
    release = RECONNECT_RELEASE if reconnect_guard is not None else RELEASE
    feature = 'smartlink-reconnect' if reconnect_guard is not None else 'smartlink'
    filename = f'HMIPlus-1.3-MOI3-1940-1988-1989-{feature}-offline-candidate.zip'
    with TemporaryDirectory(dir=out) as directory, ZipFile(base) as archive:
        work = Path(directory)
        package = json.loads(archive.read('HMI+/package.json'))
        manifest = json.loads(archive.read(HMI + 'manifest.json'))
        native = native_payload(archive, package, dump, reference)
        runtime = tile_runtime(archive.read(HMI + 'modules/tile-runtime.jar'), dump, work)
        simulator(archive, manifest, runtime, work)
        changes = {HMI + 'modules/tile-runtime.jar': runtime,
                   'HMI+/installer/engine.py': (HERE / 'engine.py').read_bytes()}
        changes.update(('HMI+/' + VARIANTS + name, value) for name, value in native.items())
        changes.update(smartlink_changes(archive, dump, reconnect_guard))
        runtime_module = next(module for module in manifest['modules'] if module['id'] == 'tile-runtime')
        config = archive.read(HMI + 'modules.properties').decode()
        config = replace_once(config, 'tile-runtime.sha256=' + runtime_module['sha256'],
                              'tile-runtime.sha256=' + sha(runtime)).encode()
        runtime_module['sha256'] = sha(runtime)
        manifest.update(release=release, config_sha256=sha(config), status='MU1940 offline candidate')
        changes.update({HMI + 'modules.properties': config, HMI + 'manifest.json': json_bytes(manifest)})
        package.update(base=package['release'], release=release,
                       sequence=SEQUENCE + int(reconnect_guard is not None))
        package['supported_firmware'].append(FIRMWARE)
        package['supported_software'].append(SOFTWARE)
        package['hmi_variants'] = {FIRMWARE: {'stock': STOCK_HMI, 'native_variant': SOFTWARE}}
        package['native_variants'][SOFTWARE] = {
            'stock': STOCK_NATIVE,
            'native_hashes': {APP: sha(native['androidauto-nav-startup']), RECEIVER: sha(native['cluster-control.so'])},
            'payload': {name: VARIANTS + name for name in native},
        }
        package['files'].update((name[5:], sha(value)) for name, value in changes.items())
        changes['HMI+/package.json'] = json_bytes(package)
        overview = archive.read('START_HERE.html').decode()
        overview, count = re.subn(r'<p>For LG MOI3 with firmware <strong>H42\.325\.153</strong>.*?</p>',
                                '<p>For verified LG MOI3 stock builds MU1940 (H42.325.78), MU1988 and MU1989 '
                                '(H42.325.153). MU1940 adds HMI skin bindings, Android Auto cluster support, '
                                'a Simplenav empty-route guard, and the CarPlay altitude correction. '
                                'Parked vehicle validation is pending for MU1940.</p>', overview)
        if count != 1:
            raise ValueError('Unexpected support text in the baseline')
        changes['START_HERE.html'] = overview.encode()
        reconnect_notes = (b'- Add lonsdaleite\'s CarPlay/Bluetooth reconnect guard on verified MU1988 and MU1989 audio builds.\n'
                           if reconnect_guard is not None else b'')
        changes['CHANGELOG.md'] = (b'## MU1940 offline candidate\n\n'
                                   b'- Add the MU1940 gauge skin bindings from PR #91.\n'
                                   b'- Port the Android Auto cluster receiver and warm-start navigation fix.\n'
                                   b'- Add the MU1940 Simplenav and CarPlay altitude fixes from lonsdaleite.\n'
                                   + reconnect_notes + b'\n'
                                   + archive.read('CHANGELOG.md'))
        staged = work / filename
        with ZipFile(staged, 'w') as result:
            for item in archive.infolist():
                result.writestr(copy(item), changes.get(item.filename, archive.read(item)))
            for name in sorted(changes.keys() - set(archive.namelist())):
                item = ZipInfo(name)
                item.compress_type = ZIP_DEFLATED
                item.external_attr = 0o644 << 16
                result.writestr(item, changes[name])
        with ZipFile(staged) as result:
            if result.testzip() is not None or any(result.read(name) !=
                    (changes[name] if name in changes else archive.read(name)) for name in result.namelist()):
                raise ValueError('Candidate ZIP readback differs')
        digest = sha(staged.read_bytes())
        target = out / filename
        if target.exists() and sha(target.read_bytes()) != digest:
            raise ValueError('Existing candidate differs. Choose a new output directory.')
        staged.replace(target)
        (out / (filename + '.sha256')).write_bytes((digest + '  ' + filename + '\n').encode())
        (work / 'mu1940-simulator.jar').replace(out / 'mu1940-simulator.jar')
    print(target)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--dump', type=Path, required=True)
    parser.add_argument('--reference-dump', type=Path, required=True)
    parser.add_argument('--base', type=Path, default=BASE)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--reconnect-guard', type=Path,
                        help='Pinned lonsdaleite lg-moi3-fixes v1.3.0 src/mute_guard.py')
    parsed = parser.parse_args()
    build(parsed.dump, parsed.reference_dump, parsed.base, parsed.out, parsed.reconnect_guard)

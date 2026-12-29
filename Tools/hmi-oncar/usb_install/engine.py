#!/usr/bin/env python
"""HMI+ local installer. Python 2.7/3 stdlib; no package downloads.

The CLI always addresses the real device. Tests inject a separate filesystem and
command runner through Device, never through environment variables or USB input.
The managed maintenance request may start key-only SSH on the fixed car endpoint.
"""
from __future__ import print_function
import errno
import glob
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import time
import types
import uuid
import zipfile
import xml.etree.ElementTree as ET

# The USB stick may contain Python's old compatibility.pyc from an earlier
# install. Execute the listed source file, never an unlisted bytecode cache.
sys.dont_write_bytecode = True
_compatibility_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'compatibility.py')
compatibility = types.ModuleType('compatibility')
compatibility.__file__ = _compatibility_path
with open(_compatibility_path, 'rb') as _compatibility_source:
    eval(compile(_compatibility_source.read(), _compatibility_path, 'exec'), compatibility.__dict__)

HOME = '/vw/hmiplus'
UNINSTALL = HOME + '-uninstall.json'
SIGNAL_PROFILE = '/vw/moi3-signal-test.conf'
UNINSTALL_DIRS = ('/vw/moi3-hmi-trial', '/vw/moi3-aa-cluster', '/vw/moi3-hmi-observations', HOME)
ENTRY = '/vw/hmi/runHMI.sh'
HOOK = '/vw/hmiroot.sh'
AUDIO = '/data/lge/audiomgnt/audiotable/MIB3_Audiotable_MQB37w.xml'
FACTORY_AUDIO = '/lge/app_ro/audiomgnt/audiotable/MIB3_Audiotable_MQB37w.xml'
SCHEMA = '/lge/app_ro/audiomgnt/audiotable/MIB3_Audiotable17.xsd'
BEGIN = '# BEGIN HMI+ USB BOOT'
END = '# END HMI+ USB BOOT'
ACTIONS = ('preview', 'install', 'rollback', 'restore-stock', 'uninstall', 'diagnostics', 'reboot')
SSH_ACTION = 'start-ssh'
SSH_UNIT = 'hmiplus-maintenance-ssh.service'
SSH_ENDPOINT = '192.168.1.4:54321'
SSH_PID_FILE = '/run/hmiplus-maintenance-ssh.pid'
SSH_HOST_KEYS = ('/var/lib/dropbear/dropbear_ecdsa_host_key', '/var/lib/dropbear/dropbear_rsa_host_key')
USB_RECOVERY_MARKER = 'HMI_PLUS_RECOVERY.txt'
USB_RECOVERY_CONTENT = (b'START_FACTORY_HMI', b'START_FACTORY_HMI\n', b'START_FACTORY_HMI\r\n')
SOUND_FILES = {
    'welcome': ('20180523_SEAT_MIB_Welcome_1.wav', '2b06a123e69f91e5236667d08b936bdd521e15d1854cdeab5d2f574ae084c43c'),
    'goodbye': ('20180523_SEAT_MIB_Leaving_2.wav', 'c3c28bca232b6100c3ec880ff05e88a96402d9d7cf31ff8c37c693f2b2592121'),
}
SOUND_ACTIONS = tuple('sound-'+action+'-'+kind for action in ('import', 'export', 'restore') for kind in sorted(SOUND_FILES))
SOUND_MAX_BYTES = 4 * 1024 * 1024
SOUND_MAX_FRAMES = 15 * 48000
STARTSCREEN_ACTIONS = ('startscreen-export', 'startscreen-import')
RESOURCE_ACTIONS = ('resources-export', 'resources-import')
ASSET_TRANSFER_ACTIONS = STARTSCREEN_ACTIONS + RESOURCE_ACTIONS
SKIN_IMAGE_ACTION = re.compile(r'^skin-images-(export|import)-(skin[0-9]{1,3})$')
STARTSCREEN_ROOT = '/lge/app_rw/startscreen'
STARTSCREEN_MAX_BYTES = 8 * 1024 * 1024


class Stop(Exception):
    pass


class SoundError(Stop):
    def __init__(self, code):
        self.code = code
        Stop.__init__(self, code)


def digest(path):
    h = hashlib.sha256()
    with open(path, 'rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            h.update(block)
    return h.hexdigest()


def read(path):
    with open(path, 'rb') as stream:
        return stream.read()


def text(path):
    return read(path).decode('utf-8')


def regular(path):
    if not os.path.isfile(path) or os.path.islink(path):
        raise Stop('Expected a regular file: ' + path)
    return path


def mkdir(path):
    if os.path.lexists(path):
        if not os.path.isdir(path) or os.path.islink(path):
            raise Stop('Expected a real directory: ' + path)
    else:
        os.makedirs(path)


def copy_xattrs(source, target):
    if hasattr(os, 'listxattr'):
        for name in os.listxattr(source):
            os.setxattr(target, name, os.getxattr(source, name))
    elif sys.platform.startswith('linux'):
        import ctypes
        libc = ctypes.CDLL(None, use_errno=True)
        source, target = source.encode('utf-8'), target.encode('utf-8')
        size = libc.listxattr(source, None, 0)
        if size < 0:
            raise Stop('Cannot preserve file security attributes')
        names = ctypes.create_string_buffer(size)
        if size and libc.listxattr(source, names, size) != size:
            raise Stop('Cannot read file security attributes')
        for name in names.raw.split(b'\0'):
            if not name:
                continue
            length = libc.getxattr(source, name, None, 0)
            if length < 0:
                raise Stop('Cannot read security attribute')
            value = ctypes.create_string_buffer(length)
            if libc.getxattr(source, name, value, length) != length or libc.setxattr(target, name, value, length, 0):
                raise Stop('Cannot preserve security attribute')


def atomic(path, value, mode=0o644):
    mkdir(os.path.dirname(path))
    if os.path.lexists(path) and (os.path.islink(path) or not os.path.isfile(path)):
        raise Stop('Refusing to replace non-regular file: ' + path)
    fd, temporary = tempfile.mkstemp(prefix='.hmiplus-', dir=os.path.dirname(path))
    try:
        with os.fdopen(fd, 'wb') as stream:
            stream.write(value.encode('utf-8') if not isinstance(value, bytes) else value)
            stream.flush()
            os.fsync(stream.fileno())
        os.chmod(temporary, mode)
        if os.path.exists(path):
            info = os.stat(path)
            os.chmod(temporary, stat.S_IMODE(info.st_mode))
            if hasattr(os, 'chown'):
                os.chown(temporary, info.st_uid, info.st_gid)
            copy_xattrs(path, temporary)
        os.rename(temporary, path)
        sync_directory(os.path.dirname(path))
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)


def sync_directory(path):
    fd = os.open(path, os.O_RDONLY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)


def save(path, value):
    atomic(path, json.dumps(value, indent=2, sort_keys=True) + '\n')


def load(path):
    return json.loads(text(regular(path)))


def native_variants(package):
    variants = package.get('native_variants')
    extra = package.get('native_variant_1940')
    if extra is None or variants is None:
        return variants
    if not isinstance(variants, dict) or '1940' in variants:
        raise Stop('Invalid extended native variant inventory')
    merged = dict(variants)
    merged['1940'] = extra
    return merged


def files(root):
    if os.path.islink(root) or not os.path.isdir(root):
        raise Stop('Expected a real payload directory: ' + root)
    result = {}
    for base, directories, names in os.walk(root):
        for name in directories + names:
            if os.path.islink(os.path.join(base, name)):
                raise Stop('Symlinks are not accepted: ' + name)
        for name in names:
            path = regular(os.path.join(base, name))
            result[os.path.relpath(path, root).replace(os.sep, '/')] = digest(path)
    return result


def copy_listed_tree(usb, staging, inventory, prefix, destination):
    """Copy only verified package members; leave unrelated USB files behind."""
    target_root = os.path.join(staging, destination)
    mkdir(target_root)
    for name in sorted(inventory):
        if not name.startswith(prefix):
            continue
        relative = name[len(prefix):]
        source = regular(os.path.join(usb, name))
        target = os.path.join(target_root, relative)
        mkdir(os.path.dirname(target))
        shutil.copy2(source, target)


def verify(root, inventory):
    for name, expected in inventory.items():
        if not re.match(r'^[A-Za-z0-9_./+ -]+$', name) or name.startswith('/') or '..' in name.split('/'):
            raise Stop('Unsafe inventory path')
        path = os.path.join(root, name)
        ancestor = os.path.dirname(path)
        while ancestor != root:
            if os.path.islink(ancestor):
                raise Stop('Symlink in inventory path')
            ancestor = os.path.dirname(ancestor)
        if digest(regular(path)) != expected:
            raise Stop('Checksum mismatch: ' + name)


def attributes(path):
    try:
        with zipfile.ZipFile(regular(path)) as archive:
            value = archive.read('META-INF/MANIFEST.MF').decode('utf-8').replace('\r\n', '\n').replace('\n ', '')
            return dict(line.split(': ', 1) for line in value.split('\n\n', 1)[0].splitlines() if ': ' in line)
    except (KeyError, ValueError, zipfile.BadZipfile):
        raise Stop('Invalid HMI+ module: ' + os.path.basename(path))


def module_id(path, target, reference=None):
    attrs = attributes(path)
    identity = attrs.get('Moi3-Module-Id', '')
    if not re.match(r'^[a-z][a-z0-9-]{0,47}$', identity) or attrs.get('Moi3-Module-Api') != '1':
        raise Stop('Unsupported module contract: ' + os.path.basename(path))
    accepted = (target, reference) if reference is not None else (target,)
    if attrs.get('Moi3-Target-Main-SHA256') not in accepted:
        raise Stop('Module targets a different firmware: ' + identity)
    return identity


def patch_audio(data):
    """Preserve bytes outside four XML attribute values; reject unknown layouts."""
    try:
        root = ET.fromstring(data)
    except ET.ParseError:
        raise Stop('Malformed audio table')
    if root.tag != 'audiotable' or root.findtext('versioninfo/xml_schema_version') != '17':
        raise Stop('Unsupported audio-table schema')
    updates = {}
    for name in ('Sound_ANDROIDAUTO_MEDIA', 'Sound_CARPLAY_MEDIA'):
        nodes = root.findall(".//soundsetting[@name='%s']" % name)
        if len(nodes) != 1:
            raise Stop('Ambiguous audio setting: ' + name)
        for tag, expected, replacement in (
                ('gainoffset', 'gainoffset_' + name[6:], 'gainoffsetBT'),
                ('sourceEQ', 'sourceEQ_MediaStreaming', 'sourceEQ_BTAudio')):
            matches = nodes[0].findall(tag)
            if len(matches) != 1 or matches[0].get('ref') not in (expected, replacement):
                raise Stop('Unexpected audio reference: ' + name + '/' + tag)
            updates[(name, tag)] = replacement
    original = data.decode('utf-8')
    changed = original
    for name in ('Sound_ANDROIDAUTO_MEDIA', 'Sound_CARPLAY_MEDIA'):
        pattern = r'(<soundsetting\b[^>]*\bname="' + name + r'"[^>]*>)(.*?)(</soundsetting>)'
        matches = list(re.finditer(pattern, changed, re.S))
        if len(matches) != 1:
            raise Stop('Unsupported audio XML layout: ' + name)
        match = matches[0]
        block = match.group(2)
        for tag in ('gainoffset', 'sourceEQ'):
            block, count = re.subn(r'(<'+tag+r'\s+ref=")[^"]+("\s*/>)',
                                  lambda m: m.group(1)+updates[(name, tag)]+m.group(2), block)
            if count != 1:
                raise Stop('Unsupported audio XML element: ' + tag)
        changed = changed[:match.start(2)] + block + changed[match.end(2):]
    # Structural proof that the only semantic changes are the selected refs.
    after = ET.fromstring(changed.encode('utf-8'))
    for (name, tag), replacement in updates.items():
        root.find(".//soundsetting[@name='%s']/%s" % (name, tag)).set('ref', replacement)
    if ET.tostring(root) != ET.tostring(after):
        raise Stop('Unexpected audio-table changes')
    return changed.encode('utf-8')


class Device(object):
    def __init__(self, root='', runner=None):
        self.root = root
        self.runner = runner or self.command
        self.home = self.p(HOME)
        self.usb = None
        self.support = None
        self.request_id = None

    def p(self, path):
        return os.path.join(self.root, path.lstrip('/')) if self.root else path

    def command(self, args, timeout=60):
        # Python 2 has no subprocess timeout. Kill a hung tool from a timer.
        import threading
        process = subprocess.Popen(args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        timer = threading.Timer(timeout, process.kill)
        timer.start()
        try:
            output = process.communicate()[0].decode('utf-8', 'replace')
        finally:
            timer.cancel()
        if process.returncode:
            raise Stop('Command failed: %s\n%s' % (args[0], output[-3000:]))
        return output

    def vw_mount_options(self):
        # The pinned stock firmware mounts its HMI partition here. Never
        # remount an unexpected device or a bind mount supplied by another
        # installer. /proc/mounts reflects this process's mount namespace.
        try:
            rows = read(self.p('/proc/mounts')).decode('utf-8', 'replace').splitlines()
        except (IOError, OSError) as error:
            raise Stop('Cannot inspect /vw mount: ' + str(error))
        mounts = [row.split() for row in rows if len(row.split()) >= 4 and row.split()[1] == '/vw']
        if len(mounts) != 1 or mounts[0][0] != '/dev/mmcblk0p55' or mounts[0][2] != 'ext4':
            raise Stop('Unexpected /vw mount; refusing to remount it')
        return set(mounts[0][3].split(','))

    def ensure_vw_writable(self):
        options = self.vw_mount_options()
        if 'rw' not in options:
            if 'ro' not in options:
                raise Stop('Cannot determine whether /vw is read-write')
            # The target-only remount works on some units; others need the
            # explicit stock device. Capture the first error so the USB entry
            # can record it in HMI+/logs/software-update.log.
            command = ['sh', '-c',
                       'mount -o remount,rw /vw 2>&1 || mount -o remount,rw /dev/mmcblk0p55 /vw']
            try:
                output = self.runner(command, timeout=20)
            except (Stop, IOError, OSError) as error:
                raise Stop('Cannot remount /vw read-write: ' + str(error))
            if output.strip():
                print('HMI+: /vw remount output: ' + output.strip(), file=sys.stderr)
            if 'rw' not in self.vw_mount_options():
                raise Stop('/vw remained read-only after remount')
        try:
            # A successful remount command alone does not prove that the
            # partition accepts writes. TemporaryFile leaves no marker.
            with tempfile.TemporaryFile(prefix='.hmiplus-write-check-', dir=self.p('/vw')) as probe:
                probe.write(b'1')
                probe.flush()
                os.fsync(probe.fileno())
        except (IOError, OSError) as error:
            raise Stop('/vw is not writable: ' + str(error))

    def label(self, path, access='hmi::app', execute=None):
        command = ['chsmack', '-a', access]
        if execute:
            command += ['-e', execute]
        self.runner(command + [path])

    def emit(self, state, message, **extra):
        record = dict(state=state, message=message, updated=int(time.time()), **extra)
        if self.request_id is not None:
            record['request_id'] = self.request_id
        # /run is cleared by a full reboot. Keep the pending flag across further
        # status messages (such as diagnostics) within this boot only.
        previous = self.p('/run/hmiplus/status.json')
        if os.path.isfile(previous) and not os.path.islink(previous):
            try:
                if load(previous).get('reboot') == 'required':
                    record.setdefault('reboot', 'required')
            except (IOError, ValueError):
                pass
        try:
            current = self.current()
            if current:
                installed = load(os.path.join(current, 'installed.json'))
                record.setdefault('installed', installed['release'])
                if not self.support:
                    self.support = installed.get('compatibility')
                record.setdefault('audio','enabled' if installed.get('audio_enabled',True) else 'skipped: '+installed.get('audio_reason','unsupported table'))
        except (Stop, IOError, ValueError):
            pass
        if self.support:
            record.update(firmware=self.support['version'], support=self.support['status'],
                          cluster='enabled' if self.support['native_enabled'] else 'skipped: native binaries differ')
            prefix = self.support['version']+' ('+self.support['status']+'). '
            record['message'] = prefix
            if not self.support['native_enabled']:
                record['message'] += 'Cluster maps: skipped. '
            if record.get('audio','').startswith('skipped:'):
                record['message'] += 'Audio: skipped. '
            record['message'] += message
        print('HMI+: ' + record['message'])
        mkdir(self.p('/run/hmiplus'))
        save(self.p('/run/hmiplus/status.json'), record)
        # Properties are bounded, single-line and consumed by the native HMI.
        value = ''.join('%s=%s\n' % (key, str(val).replace('\n', ' ').replace('\\', '/')) for key, val in sorted(record.items()))
        atomic(self.p('/run/hmiplus/status.properties'), value)
        self.label(self.p('/run/hmiplus/status.properties'))
        if os.path.isdir(self.home):
            try:
                mkdir(os.path.join(self.home, 'logs'))
                atomic(os.path.join(self.home, 'logs/result.txt'), value)
            except (IOError, OSError, Stop):
                # The USB result remains authoritative if /vw is read-only.
                pass
        if self.usb and os.path.isdir(self.usb) and os.path.isfile(os.path.join(self.usb, 'package.json')):
            try:
                atomic(os.path.join(self.usb, 'result.txt'), 'HMI+\n' + value)
                mkdir(os.path.join(self.usb, 'logs'))
                save(os.path.join(self.usb, 'logs/latest.json'), record)
            except (IOError, OSError, Stop):
                pass
        return record

    def current(self):
        pointer = os.path.join(self.home, 'current')
        if not os.path.exists(pointer):
            return None
        name = text(regular(pointer)).strip()
        if not re.match(r'^[a-zA-Z0-9-]{1,80}$', name):
            raise Stop('Invalid installed release pointer')
        path = os.path.join(self.home, 'releases', name)
        if os.path.islink(path) or not os.path.isdir(path):
            raise Stop('Missing installed release')
        return path

    def usb_root(self, supplied=None):
        candidates = [supplied] if supplied else glob.glob(self.p('/tmp/USB/PORT*/PART*/HMI+'))
        candidates = [os.path.abspath(p) for p in candidates if p and os.path.isfile(os.path.join(p, 'package.json'))]
        if len(candidates) != 1:
            raise Stop('Insert one HMI+ USB package; remove other update sticks')
        self.usb = candidates[0]
        if os.path.islink(self.usb):
            raise Stop('USB package must be a real directory')
        return self.usb

    def package(self, supplied=None):
        usb = self.usb_root(supplied)
        package = load(os.path.join(usb, 'package.json'))
        if package.get('format') != 1 or package.get('firmware') != 'H42.325.153':
            raise Stop('Unsupported HMI+ package')
        if not re.match(r'^[A-Za-z0-9-]{1,50}$', package.get('release', '')):
            raise Stop('Invalid package release')
        verify(usb, package['files'])
        for directory in ('modules', 'esd'):
            path = os.path.join(usb, directory)
            if os.path.lexists(path) and (not os.path.isdir(path) or os.path.islink(path)):
                raise Stop('Expected a real USB ' + directory + ' folder')
        # A USB host can add files such as .DS_Store, resource forks or a Python
        # cache. They are never trusted or copied; every listed file remains
        # mandatory and checksum-verified above.
        return package

    def preflight(self, package):
        if os.geteuid() != 0 and not self.root:
            raise Stop('Root access is required')
        self.support = self.platform(package)
        if package.get('other_firmware') == 'reject' and self.support['status'] != 'supported':
            raise Stop('This release requires a verified HMI firmware build')
        if package.get('requires_native_aa') and not self.support['native_enabled']:
            raise Stop('This release requires the verified Android Auto executable and receiver')
        for tool in ('chsmack', 'sha256sum', 'xmllint', 'systemctl', 'sh', 'curl', 'flock'):
            self.runner(['sh', '-c', 'command -v ' + tool])
        hook = text(regular(self.p(HOOK)))
        if not hook.startswith('#!/bin/sh\n'):
            raise Stop('Unsupported hmiroot script')
        self.runner(['sh', '-n', self.p(HOOK)])
        if not os.path.isfile(os.path.join(self.home, 'owner.json')):
            if self.needs_launcher_adaptation():
                source = text(regular(self.p(ENTRY)))
                try:
                    compatibility.adapt(source, text(os.path.join(self.usb,'system/hmi/runHMI.modules.sh')),
                                        text(os.path.join(self.usb,'system/hmi/validate.sh')),
                                        self.support['main'],self.support['main_sha256'],self.reference(package))
                except ValueError as error:
                    raise Stop(str(error))
            for path in ('/vw/moi3-hmi-persistent', '/vw/moi3-aa-cluster', '/vw/moi3-hmi-trial'):
                if os.path.lexists(self.p(path)):
                    raise Stop('Existing development installation: ' + path)
            if re.search(r'MOI3.*BOOT|HMI\+.*BOOT', hook):
                raise Stop('An unknown startup modification is present')
            if os.path.lexists(self.home) and not os.path.isfile(os.path.join(self.home, 'staging-format')):
                raise Stop('Unknown HMI+ directory')
        else:
            self.verify_owned(require_current=False)
            if self.current() and package['sequence'] < load(os.path.join(self.current(), 'installed.json'))['sequence']:
                raise Stop('USB release is older; use Roll back or a newer package')

    def reference(self, package):
        return package['stock'][compatibility.REFERENCE_MAIN]

    def needs_launcher_adaptation(self):
        return (self.support['status'] == 'experimental' or
                self.support['main'] != compatibility.REFERENCE_MAIN)

    def platform(self, package):
        try:
            main, version = compatibility.identify(glob.glob(self.p('/vw/hmi/jar/MIBHMI-STD-*-bin.jar')))
        except ValueError as error:
            raise Stop(str(error))
        main_path = main[len(self.root):] if self.root else main
        owned = os.path.join(self.home,'owner.json')
        owner = load(owned) if os.path.isfile(owned) else None
        launcher = os.path.join(self.home,'stock/runHMI.sh') if owner else self.p(ENTRY)
        paths = [main_path,'/vw/hmi/Resources/skin2/viewhandler.jar','/lib/systemd/system/vw-hmi.service']
        platform = dict((path,digest(regular(self.p(path)))) for path in paths)
        platform[ENTRY] = digest(regular(launcher))
        native = dict((path,digest(regular(self.p(path)))) for path in package['native_paths'])
        if owner:
            original = owner.get('platform')
            if original is None:
                # Existing usb01 installations were admitted only against these pins.
                original = dict((path,package['stock'][path]) for path in paths+[ENTRY])
            if platform != original:
                raise Stop('Firmware changed since installation; retain backups and restore/reinstall for this unit')
            native_original = owner.get('native_stock',dict((path,package['stock'][path]) for path in package['native_paths']))
            releases = [self.current()]
            selected = self.p('/run/hmiplus/release')
            if os.path.isfile(selected):
                boot_release=text(regular(selected)).strip()
                if os.path.dirname(boot_release)!=os.path.join(self.home,'releases') or os.path.islink(boot_release):
                    raise Stop('Unexpected boot release')
                releases.append(boot_release)
            for path,actual in native.items():
                allowed=[native_original[path]]
                for release in releases:
                    if release:
                        meta=load(os.path.join(release,'installed.json'))
                        verify(release,meta['files'])
                        if meta.get('compatibility',{}).get('native_enabled',True):allowed.append(meta['native_hashes'][path])
                if actual not in allowed:raise Stop('Native component changed since installation: '+path)
        else:
            native_original=native
        supported = version=='H42.325.153' and all(platform.get(path)==package['stock'].get(path) for path in platform)
        variants = native_variants(package)
        selected = None
        if variants is None:
            native_enabled = all(native_original[path]==package['stock'][path] for path in package['native_paths'])
        else:
            # A software-version label alone is insufficient: both native
            # originals must match one and only one verified stock pair.
            if not isinstance(variants, dict) or set(variants) not in (
                    set(('1988', '1989')), set(('1940', '1988', '1989'))):
                raise Stop('Invalid native variant inventory')
            if not isinstance(variants['1989'], dict):
                raise Stop('Invalid default native variant')
            if (variants['1989'].get('stock') != dict((path, package['stock'][path]) for path in package['native_paths']) or
                    variants['1989'].get('native_hashes') != package['native_hashes']):
                raise Stop('Default native variant differs from the legacy package pins')
            matching = []
            for name, item in variants.items():
                if (not isinstance(item, dict) or
                        set(item.get('stock', {})) != set(package['native_paths']) or
                        set(item.get('native_hashes', {})) != set(package['native_paths'])):
                    raise Stop('Invalid native variant pins')
                if all(native_original[path] == item['stock'][path] for path in package['native_paths']):
                    matching.append(name)
            if len(matching) > 1:
                raise Stop('Ambiguous native stock pair')
            selected = matching[0] if matching else None
            native_enabled = selected is not None
        hmi_variant = package.get('hmi_variants', {}).get(version)
        if hmi_variant is not None:
            supported = (platform == hmi_variant['stock'] and
                         selected == hmi_variant['native_variant'])
            native_enabled = supported
        elif selected == '1940':
            native_enabled = False
        if not native_enabled and (hmi_variant is not None or selected == '1940'):
            selected = None
        result = dict(version=version,status='supported' if supported else 'experimental',main=main_path,
                      main_sha256=platform[main_path],platform=platform,native_stock=native_original,native_enabled=native_enabled)
        if variants is not None:
            result['native_variant'] = selected or 'unknown'
        return result

    def verify_owned(self, require_current=True, verify_payload=True):
        meta = load(os.path.join(self.home, 'owner.json'))
        verify(self.home, meta['files'])
        try:
            current = self.current()
        except Stop:
            if require_current or verify_payload:
                raise
            current = None
        if digest(self.p(ENTRY)) not in (meta['wrapper_sha256'], meta['stock_entry_sha256']):
            raise Stop('HMI startup was changed by another installation')
        hook = text(self.p(HOOK))
        block_ok = hook.count(BEGIN) == 1 and hook.count(END) == 1 and self.owned_hook_block(hook) is not None
        if not block_ok and not (not current and BEGIN not in hook and END not in hook):
            raise Stop('HMI+ startup block was changed')
        if require_current and not current:
            raise Stop('HMI+ is restored to stock; use recovery reinstall instructions')
        if current and verify_payload:
            verify(current, load(os.path.join(current, 'installed.json'))['files'])

    def audio(self):
        path = self.p(AUDIO)
        source = path if os.path.exists(path) else self.p(FACTORY_AUDIO)
        data = read(regular(source))
        patched = patch_audio(data)
        fd, temp = tempfile.mkstemp(suffix='.xml')
        try:
            with os.fdopen(fd, 'wb') as stream:
                stream.write(patched)
            self.runner(['xmllint', '--noout', '--schema', self.p(SCHEMA), temp])
        finally:
            os.unlink(temp)
        return data, patched, os.path.exists(path)

    def audio_plan(self):
        try:
            original,patched,existed=self.audio()
            return original,patched,existed,True,''
        except (Stop,IOError,OSError) as error:
            if self.support['status']!='experimental':raise
            path=self.p(AUDIO)
            existed=os.path.isfile(path) and not os.path.islink(path)
            original=read(path) if existed else b''
            return original,original,existed,False,str(error)

    def addons(self, stage, package, current):
        folder = os.path.join(stage, 'hmi/modules')
        target = self.support['main_sha256']
        reference = self.reference(package) if self.needs_launcher_adaptation() else None
        core = set(package['module_ids'])
        extra = {}
        if current:
            old = load(os.path.join(current, 'installed.json'))
            bundled = set(old['module_ids'])
            # These verified USB releases list Time in their protected HMI manifests,
            # but omit it from the advisory module_ids. Recognize only that
            # exact verified bundled JAR for a later 17-ID release.
            if old.get('release') in ('20261204-usb20', '20261205-usb21',
                                      '20261205-usb22-admin-test', '20261207-usb23',
                                      '20261207-usb25', '20261207-usb26-test',
                                      '20261207-usb28-dual-beta') and 'time' not in bundled:
                manifest_path = os.path.join(current, 'hmi/manifest.json')
                manifest_hash = old.get('files', {}).get('hmi/manifest.json')
                if manifest_hash and digest(regular(manifest_path)) == manifest_hash:
                    manifest = load(manifest_path)
                    for item in manifest.get('modules', []):
                        if item.get('id') == 'time' and item.get('jar') == 'modules/time.jar':
                            path = os.path.join(current, 'hmi/modules/time.jar')
                            expected = old['files'].get('hmi/modules/time.jar')
                            if expected and item.get('sha256') == expected and digest(regular(path)) == expected:
                                bundled.add('time')
                            break
            for path in glob.glob(os.path.join(current, 'hmi/modules/*.jar')):
                identity = module_id(path, target, reference)
                if identity not in bundled:
                    extra[identity] = path
        seen = set()
        for path in sorted(glob.glob(os.path.join(self.usb, 'modules/*'))):
            if not path.lower().endswith('.jar'):
                continue
            identity = module_id(path, target, reference)
            if identity in core or identity in seen:
                raise Stop('Duplicate or bundled custom module ID: ' + identity)
            seen.add(identity)
            extra[identity] = path
        if core.intersection(extra):
            raise Stop('A custom module conflicts with a bundled module')
        for identity, path in extra.items():
            shutil.copyfile(regular(path), os.path.join(folder, identity+'.jar'))
        return sorted(extra)

    def validate_modules(self, stage):
        for name in ('validate.sh', 'runHMI.modules.sh'):
            path = os.path.join(stage, 'hmi', name)
            value = text(path).replace('@HOME@', stage)
            atomic(path, value, 0o755)
            os.chmod(path, 0o755)
            self.label(path, execute='hmi::app')
            self.runner(['sh', '-n', path])
        report = self.runner([os.path.join(stage, 'hmi/validate.sh')], timeout=90)
        if 'REJECTED ' in report or '[HMI+ VALIDATED]' not in report:
            raise Stop('Module discovery/linkage rejected the staged set:\n' + report[-3000:])

    def reclaim_old_install_data(self):
        """Remove only unreferenced installer-owned payloads, under the install lock.

        Preferences, stock backups, the active and rollback releases, the
        boot-selected release, and the recovery journal are never candidates.
        Unknown directories and any tree containing a symlink are left alone.
        """
        home = self.home
        if os.path.islink(home) or not os.path.isfile(os.path.join(home, 'staging-format')):
            return 0
        releases = os.path.join(home, 'releases')
        transactions = os.path.join(home, 'transactions')
        if os.path.islink(releases) or os.path.islink(transactions):
            return 0
        protected_releases = set()
        for pointer in ('current', 'previous'):
            path = os.path.join(home, pointer)
            if os.path.isfile(path) and not os.path.islink(path):
                name = text(path).strip()
                if re.match(r'^[A-Za-z0-9-]{1,80}$', name):
                    protected_releases.add(name)
        selected = self.p('/run/hmiplus/release')
        if os.path.isfile(selected) and not os.path.islink(selected):
            path = text(selected).strip()
            if os.path.dirname(path) == releases:
                protected_releases.add(os.path.basename(path))
        protected_transactions = set()
        journal = os.path.join(home, 'journal.json')
        if os.path.isfile(journal) and not os.path.islink(journal):
            record = load(journal)
            path = record.get('release', '')
            if os.path.dirname(path) == releases:
                protected_releases.add(os.path.basename(path))
            path = record.get('backup', '')
            if os.path.dirname(path) == transactions:
                protected_transactions.add(os.path.basename(path))
            if record.get('state') == 'pending':
                return 0

        def safe_tree(path):
            if os.path.islink(path) or not os.path.isdir(path):
                return False
            for base, directories, names in os.walk(path, followlinks=False):
                for name in directories + names:
                    if os.path.islink(os.path.join(base, name)):
                        return False
            return True

        removed = 0
        if os.path.isdir(releases):
            for name in os.listdir(releases):
                path = os.path.join(releases, name)
                if (name not in protected_releases and
                        re.match(r'^[A-Za-z0-9-]{1,80}$', name) and
                        os.path.isfile(os.path.join(path, 'installed.json')) and
                        safe_tree(path)):
                    shutil.rmtree(path)
                    removed += 1
        if os.path.isdir(transactions):
            for name in os.listdir(transactions):
                path = os.path.join(transactions, name)
                if (name not in protected_transactions and
                        re.match(r'^[0-9]{13}$', name) and
                        os.path.isfile(os.path.join(path, 'before.json')) and
                        safe_tree(path)):
                    shutil.rmtree(path)
                    removed += 1
        for name in os.listdir(home):
            path = os.path.join(home, name)
            if re.match(r'^stage-[A-Za-z0-9_-]{6,24}$', name) and safe_tree(path):
                shutil.rmtree(path)
                removed += 1
        return removed

    def stage(self, package, report_progress=False):
        mkdir(self.home)
        self.label(self.home)
        atomic(os.path.join(self.home, 'staging-format'), '1\n')
        mkdir(os.path.join(self.home, 'releases'))
        self.reclaim_old_install_data()
        needed = sum(os.path.getsize(os.path.join(self.usb, name)) for name in package['files']) * 3 + 32*1024*1024
        space = os.statvfs(self.home)
        if space.f_bavail * space.f_frsize < needed:
            raise Stop('Insufficient free space for payload, validation, and recovery after cleaning old HMI+ releases')
        staging = tempfile.mkdtemp(prefix='stage-', dir=self.home)
        try:
            for name in ('hmi', 'cluster'):
                copy_listed_tree(self.usb, staging, package['files'], 'system/'+name+'/', name)
            copy_listed_tree(self.usb, staging, package['files'], 'installer/', 'installer')
            current = self.current()
            extras = self.addons(staging, package, current)
            esd = os.path.join(staging, 'esd')
            source = os.path.join(current, 'esd') if current else self.p('/etc/gem/esd')
            # Factory firmware may expose its ESD directory through a symlink.
            # Follow that read-only source, but never accept symlinked USB inputs.
            if not current:
                source = os.path.realpath(source)
            mkdir(esd)
            if not os.path.isdir(source) or os.path.islink(source):
                raise Stop('Cannot read the original ESD directory; no startup changes made')
            for path in glob.glob(os.path.join(source, '*.esd')):
                original = path if current else os.path.realpath(path)
                shutil.copyfile(regular(original), os.path.join(esd, os.path.basename(path)))
            for path in glob.glob(os.path.join(self.usb, 'esd/*.esd')):
                shutil.copyfile(regular(path), os.path.join(esd, os.path.basename(path)))
            original, patched, existed, audio_enabled, audio_reason = self.audio_plan()
            atomic(os.path.join(staging, 'audio.xml'), patched)
            save(os.path.join(staging, 'audio-before.json'), dict(existed=existed, sha256=hashlib.sha256(original).hexdigest()))
            atomic(os.path.join(staging, 'audio-before.xml'), original)
            # Check copied immutable payload again, detecting removal/change during copying.
            for name in ('hmi', 'cluster'):
                expected = dict((key[len('system/'+name+'/'):], val) for key, val in package['files'].items() if key.startswith('system/'+name+'/'))
                verify(os.path.join(staging, name), expected)
            verify(os.path.join(staging, 'installer'), dict((key[len('installer/'):], val) for key, val in package['files'].items() if key.startswith('installer/')))
            variant = self.support.get('native_variant')
            if variant in ('1940', '1988'):
                # The canonical 1989 files remain compatible with the older Settings updater.
                substitutions = native_variants(package)[variant].get('payload')
                selected_names = ('androidauto-nav-startup', 'cluster-control.so', 'boot-runtime.sh')
                app_path = '/lge/app_rw/smartlink/androidauto/androidauto'
                lib_path = '/lge/app_rw/lib64/libreceiver-lib.so'
                if set(package['native_paths']) != set((app_path, lib_path)):
                    raise Stop('Unexpected Android Auto component paths')
                if not isinstance(substitutions, dict) or set(substitutions) != set(selected_names):
                    raise Stop('Invalid ' + variant + ' native payload inventory')
                for name in selected_names:
                    source_name = 'native-variants/' + variant + '/' + name
                    if substitutions[name] != source_name:
                        raise Stop('Unexpected ' + variant + ' native payload path')
                    source = os.path.join(self.usb, source_name)
                    if digest(regular(source)) != package['files'][substitutions[name]]:
                        raise Stop(variant + ' native payload changed during staging')
                    selected_path = os.path.join(staging, 'cluster', name)
                    shutil.copyfile(source, selected_path)
                    if digest(regular(selected_path)) != package['files'][substitutions[name]]:
                        raise Stop(variant + ' native payload changed while copying')
                patched = native_variants(package)[variant]['native_hashes']
                if (digest(os.path.join(staging, 'cluster/androidauto-nav-startup')) != patched[app_path] or
                        digest(os.path.join(staging, 'cluster/cluster-control.so')) != patched[lib_path]):
                    raise Stop(variant + ' selected native payload hash mismatch')
            if self.needs_launcher_adaptation():
                source=os.path.join(self.home,'stock/runHMI.sh') if os.path.isfile(os.path.join(self.home,'owner.json')) else self.p(ENTRY)
                try:
                    launchers=compatibility.adapt(text(source),text(os.path.join(staging,'hmi/runHMI.modules.sh')),
                        text(os.path.join(staging,'hmi/validate.sh')),self.support['main'],self.support['main_sha256'],self.reference(package))
                except ValueError as error:raise Stop(str(error))
                for filename,value in zip(('runHMI.modules.sh','validate.sh'),launchers):atomic(os.path.join(staging,'hmi',filename),value)
            if self.support['native_enabled']:
                atomic(os.path.join(staging,'cluster/COMPATIBLE'),'Native binary hashes matched\n')
            elif os.path.exists(os.path.join(staging,'cluster/COMPATIBLE')):
                os.unlink(regular(os.path.join(staging,'cluster/COMPATIBLE')))
            cluster_folder=os.path.join(staging,'cluster')
            cluster_files=files(cluster_folder)
            atomic(os.path.join(cluster_folder,'SHA256SUMS'),''.join(value+'  '+name+'\n' for name,value in sorted(cluster_files.items()) if name!='SHA256SUMS'))
            for base, directories, names in os.walk(staging):
                self.label(base)
                for name in names:
                    self.label(os.path.join(base, name))
            if report_progress:
                self.emit('staging', 'Validating staged HMI modules', message_id='validating', progress=55)
            self.validate_modules(staging)
            if os.path.isdir(os.path.join(staging, 'validation')):
                shutil.rmtree(os.path.join(staging, 'validation'))
            # Generated paths must refer to the final immutable directory, not staging.
            content = dict((key, value) for key, value in files(staging).items() if key.startswith(('hmi/modules/', 'esd/')) or key == 'audio.xml')
            content['package'] = digest(os.path.join(self.usb, 'package.json'))
            content['compatibility'] = self.support
            content['audio_enabled'] = audio_enabled
            identity = hashlib.sha256(json.dumps(content, sort_keys=True).encode('utf-8')).hexdigest()[:12]
            name = package['release']+'-'+identity
            final = os.path.join(self.home, 'releases', name)
            for script in ('validate.sh', 'runHMI.modules.sh'):
                path = os.path.join(staging, 'hmi', script)
                atomic(path, text(path).replace(staging, final), 0o755)
                self.label(path, execute='hmi::app')
            for path in glob.glob(os.path.join(staging, 'cluster/*')):
                base = os.path.basename(path)
                if base == 'androidauto-nav-startup':
                    os.chmod(path, 0o755); self.label(path, 'androidauto::app', 'androidauto::app')
                elif base == 'cluster-control.so':
                    os.chmod(path, 0o644)
                    self.label(path, 'common::lib')
                elif base in ('cluster-live-guarded', 'cluster-settings-validator',
                              'carplay-sender', 'carplay-supervisor', 'carplay-tile'):
                    os.chmod(path, 0o755); self.label(path, 'common::bin')
                else:
                    self.label(path, 'common::lib')
            selected_hashes = native_variants(package)[variant]['native_hashes'] if variant in ('1940', '1988') else package['native_hashes']
            metadata = dict(release=package['release'], sequence=package['sequence'], content_signature=identity, module_ids=package['module_ids'], extras=extras,
                            native_hashes=selected_hashes, compatibility=self.support,audio_enabled=audio_enabled,audio_reason=audio_reason,
                            files=files(staging), package_sha256=digest(os.path.join(self.usb, 'package.json')))
            save(os.path.join(staging, 'installed.json'), metadata)
            if os.path.exists(final):
                verify(final, load(os.path.join(final, 'installed.json'))['files'])
                shutil.rmtree(staging)
            else:
                os.rename(staging, final)
                sync_directory(os.path.dirname(final))
            return final
        finally:
            if os.path.exists(staging):
                shutil.rmtree(staging)

    def hook_block(self):
        # An older managed installation retains its original /vw/hmiplus/boot.sh.
        # Prepare /vw before invoking that helper so its cluster registration
        # also works after rolling back to a release without boot-prepare.
        # The background log is on /run because /vw may still be read-only.
        guard = '''(
 set -eu
 vw_count=0
 vw_device= vw_type= vw_options=
 while read -r device point type options rest; do
  if [ "$point" = /vw ]; then
   vw_count=$((vw_count + 1))
   vw_device=$device vw_type=$type vw_options=$options
  fi
 done </proc/mounts
 if [ "$vw_count" -ne 1 ] || [ "$vw_device" != /dev/mmcblk0p55 ] || [ "$vw_type" != ext4 ]; then
  echo 'HMI+: unexpected /vw mount; boot setup skipped'
  exit 1
 fi
 case ",$vw_options," in
  *,rw,*) ;;
  *,ro,*) mount -o remount,rw /vw 2>&1 || mount -o remount,rw /dev/mmcblk0p55 /vw ;;
  *) echo 'HMI+: unknown /vw mount mode'; exit 1 ;;
 esac
 vw_ready=0
 while read -r device point type options rest; do
  if [ "$device" = /dev/mmcblk0p55 ] && [ "$point" = /vw ] && [ "$type" = ext4 ]; then
   case ",$options," in *,rw,*) vw_ready=$((vw_ready + 1)) ;; esac
  fi
 done </proc/mounts
 if [ "$vw_ready" -ne 1 ]; then
  echo 'HMI+: /vw remained read-only; boot setup skipped'
  exit 1
 fi
 python -c 'import os,tempfile; f=tempfile.TemporaryFile(dir="/vw"); f.write(b"1"); f.flush(); os.fsync(f.fileno()); f.close()'
 /bin/sh %s/boot.sh select || true
 /bin/sh %s/boot.sh background
) >>/run/hmiplus-boot.log 2>&1 &
''' % (HOME, HOME)
        return BEGIN+'\n'+('/bin/sh %s/boot.sh select || true\n' % HOME)+guard+END+'\n'

    def previous_hook_block(self):
        # USB 03-14 used the /run log without the source-checked mount guard.
        return BEGIN+'\n'+('/bin/sh %s/boot.sh select || true\n' % HOME)+('( /bin/sh %s/boot.sh background >>/run/hmiplus-boot.log 2>&1 ) &\n' % HOME)+END+'\n'

    def legacy_hook_block(self):
        # USB 01/02 used a persistent log. Keep recognizing that exact block
        # so those installations can still update, roll back and uninstall.
        return BEGIN+'\n'+('/bin/sh %s/boot.sh select || true\n' % HOME)+('( /bin/sh %s/boot.sh background >>%s/logs/boot.log 2>&1 ) &\n' % (HOME, HOME))+END+'\n'

    def owned_hook_block(self, hook):
        for block in (self.hook_block(), self.previous_hook_block(), self.legacy_hook_block()):
            if block in hook:
                return block
        return None

    def initial(self, package, release):
        mkdir(os.path.join(self.home, 'stock'))
        shutil.copy2(self.p(ENTRY), os.path.join(self.home, 'stock/runHMI.sh'))
        shutil.copy2(self.p(HOOK), os.path.join(self.home, 'stock/hmiroot.sh'))
        helpers = ('boot.sh', 'wrapper.sh', 'engine.py', 'compatibility.py')
        helpers += tuple(name for name in ('skin_images.py', 'skin_image_names.json.gz')
                         if os.path.isfile(os.path.join(release, 'installer', name)))
        for name in helpers:
            shutil.copy2(os.path.join(release, 'installer', name), os.path.join(self.home, name))
        self.label(os.path.join(self.home, 'stock/runHMI.sh'), execute='hmi::app')
        os.chmod(os.path.join(self.home, 'stock/runHMI.sh'), 0o755)
        self.label(os.path.join(self.home, 'wrapper.sh'), execute='hmi::app')
        owned = dict((name, digest(os.path.join(self.home, name))) for name in helpers + ('stock/runHMI.sh', 'stock/hmiroot.sh'))
        shutil.copy2(os.path.join(release, 'audio-before.xml'), os.path.join(self.home, 'first-audio.xml'))
        shutil.copy2(os.path.join(release, 'audio-before.json'), os.path.join(self.home, 'first-audio.json'))
        for name in ('first-audio.xml', 'first-audio.json'):
            owned[name] = digest(os.path.join(self.home, name))
        installed=load(os.path.join(release,'installed.json'))
        save(os.path.join(self.home, 'owner.json'), dict(files=owned, stock_entry_sha256=self.support['platform'][ENTRY], wrapper_sha256=owned['wrapper.sh'],
            platform=self.support['platform'],native_stock=self.support['native_stock'],audio_managed=installed['audio_enabled'],
            signal_profile_owned=False))

    def snapshot(self, path, name):
        destination = os.path.join(self.home, 'transactions', name)
        mkdir(destination)
        record = {}
        for index, target in enumerate((ENTRY, HOOK, AUDIO, HOME+'/current', HOME+'/previous')):
            actual = self.p(target)
            exists = os.path.exists(actual)
            record[target] = dict(existed=exists)
            if exists:
                regular(actual)
                filename = str(index)
                shutil.copy2(actual, os.path.join(destination, filename))
                record[target].update(file=filename, sha256=digest(actual))
        save(os.path.join(destination, 'before.json'), record)
        save(os.path.join(self.home, 'journal.json'), dict(state='pending', backup=destination, release=path))
        self.runner(['sync'])
        return destination

    def recover(self):
        journal = os.path.join(self.home, 'journal.json')
        if not os.path.isfile(journal):
            return
        data = load(journal)
        if data['state'] != 'pending':
            return
        backup = data['backup']
        if os.path.dirname(backup) != os.path.join(self.home, 'transactions') or os.path.islink(backup):
            raise Stop('Invalid recovery journal')
        record = load(os.path.join(backup, 'before.json'))
        for target, item in record.items():
            if target not in (ENTRY, HOOK, AUDIO, HOME+'/current', HOME+'/previous'):
                raise Stop('Invalid recovery target')
            if item['existed']:
                source = os.path.join(backup, item['file'])
                if digest(regular(source)) != item['sha256']:
                    raise Stop('Recovery backup checksum mismatch')
        for target, item in record.items():
            actual = self.p(target)
            if item['existed']:
                atomic(actual, read(os.path.join(backup, item['file'])))
            elif os.path.exists(actual):
                os.unlink(regular(actual))
        save(journal, dict(state='recovered', backup=backup))
        self.runner(['sync'])

    def apply_audio(self, source):
        path = self.p(AUDIO)
        if not os.path.exists(path):
            mkdir(os.path.dirname(path))
            shutil.copy2(regular(self.p(FACTORY_AUDIO)), path)
            copy_xattrs(self.p(FACTORY_AUDIO), path)
        atomic(path, read(source))
        # Python 2 lacks xattr copying: clone the existing SMACK access label.
        self.runner(['sh', '-c', 'command -v chsmack >/dev/null'])

    def install(self, package, restart=False):
        self.emit('checking', 'Checking firmware, audio table, and package', message_id='checking', progress=10)
        self.preflight(package)
        self.ensure_vw_writable()
        self.emit('staging', 'Staging HMI modules, cluster maps, ESD, and audio', message_id='staging', progress=25)
        before = self.current()
        release = self.stage(package, report_progress=True)
        # Staging/JVM validation can take time; recheck startup ownership before commit.
        self.preflight(package)
        if before:
            old = load(os.path.join(before, 'installed.json'))
            new = load(os.path.join(release, 'installed.json'))
            if old['content_signature'] == new['content_signature']:
                return self.emit('complete', 'HMI+ is already up to date', message_id='upToDate', release=package['release'])
        if not os.path.isfile(os.path.join(self.home, 'owner.json')):
            self.initial(package, release)
        transaction = self.snapshot(release, str(int(time.time()*1000)))
        try:
            # All prospective changes are recoverable before any startup/audio edit.
            self.emit('installing', 'Installing verified HMI+ release', message_id='installing', progress=80)
            hook = text(self.p(HOOK))
            if BEGIN not in hook:
                hook = hook.replace('#!/bin/sh\n', '#!/bin/sh\n'+self.hook_block(), 1)
                atomic(self.p(HOOK), hook)
                self.label(self.p(HOOK), 'common::lib')
            else:
                previous = self.owned_hook_block(hook)
                if previous is None:
                    raise Stop('HMI+ startup block was changed')
                if previous != self.hook_block():
                    atomic(self.p(HOOK), hook.replace(previous, self.hook_block(), 1))
                    self.label(self.p(HOOK), 'common::lib')
            self.runner(['sh', '-n', self.p(HOOK)])
            atomic(self.p(ENTRY), read(os.path.join(self.home, 'wrapper.sh')), 0o755)
            self.label(self.p(ENTRY), execute='hmi::app')
            metadata=load(os.path.join(release,'installed.json'))
            if metadata.get('audio_enabled',True):
                owner_path=os.path.join(self.home,'owner.json')
                owner=load(owner_path)
                if not owner.get('audio_managed',True):
                    for name in ('xml','json'):
                        filename='first-audio.'+name
                        shutil.copy2(os.path.join(release,'audio-before.'+name),os.path.join(self.home,filename))
                        owner['files'][filename]=digest(os.path.join(self.home,filename))
                    owner['audio_managed']=True
                    save(owner_path,owner)
                self.apply_audio(os.path.join(release, 'audio.xml'))
            if before:
                atomic(os.path.join(self.home, 'previous'), os.path.basename(before)+'\n')
            self.defaults(release)
            atomic(os.path.join(self.home, 'current'), os.path.basename(release)+'\n')
            self.runner(['sync'])
            save(os.path.join(self.home, 'journal.json'), dict(state='complete', backup=transaction, release=release))
        except BaseException:
            self.recover()
            raise
        try:
            self.reclaim_old_install_data()
        except (OSError, IOError, Stop, ValueError, KeyError) as error:
            # Startup is committed. A failed housekeeping pass must not make a
            # successful install look failed or trigger an unsafe retry.
            print('HMI+: old release cleanup deferred: ' + str(error), file=sys.stderr)
        dev = self.developer()
        metadata=load(os.path.join(release,'installed.json'))
        details = dict(release=package['release'], developer=dev, reboot='required', progress=100,
                       audio='enabled' if metadata.get('audio_enabled', True) else 'skipped: '+metadata.get('audio_reason', 'unsupported table'))
        if restart:
            self.emit('installing', 'HMI+ installed. The head unit will reboot now.', message_id='restartNow', **details)
            # Give the native HMI time to poll and paint the completion message.
            time.sleep(3)
            return self.reboot(**details)
        return self.emit('complete', 'HMI+ installed. Reboot the head unit normally.', message_id='installed', **details)

    def defaults(self, release):
        settings = self.p('/vw/moi3-hmi-trial')
        mkdir(settings)
        self.label(settings)
        for name in ('cluster-map.ini', 'map-sources.ini'):
            target = os.path.join(settings, name)
            source = os.path.join(release, 'cluster', 'cluster.ini' if name == 'cluster-map.ini' else name)
            if not os.path.exists(target) and not os.path.exists(target+'.applied'):
                atomic(target, read(source), 0o600)
                self.label(target)
        cluster = self.p('/vw/moi3-aa-cluster')
        mkdir(cluster)
        if not os.path.exists(os.path.join(cluster, 'cluster.ini')):
            atomic(os.path.join(cluster, 'cluster.ini'), read(os.path.join(release, 'cluster/cluster.ini')))
            self.label(os.path.join(cluster, 'cluster.ini'), 'androidauto::app')
        profile = os.path.join(release, 'hmi/moi3-signal-test.conf')
        if os.path.isfile(profile) and not os.path.lexists(self.p(SIGNAL_PROFILE)):
            owner_path = os.path.join(self.home, 'owner.json')
            owner = load(owner_path)
            owner['signal_profile_owned'] = True
            save(owner_path, owner)
            atomic(self.p(SIGNAL_PROFILE), read(profile))
            self.label(self.p(SIGNAL_PROFILE))

    def developer(self):
        command = [self.p('/lge/app_ro/bin/ksend'), '-s', '0x40000000000', '-d', '0x800000000000000', '-b']
        try:
            reply = self.runner(command+['0x01 0x60 0x2E 0x24 0x3F 0x01'], timeout=4)
            readback = self.runner(command+['0x01 0x60 0x22 0x24 0x3F'], timeout=4)
            if not re.search(r'(?:0x)?6[eE]\s+(?:0x)?24\s+(?:0x)?3[fF]', reply) or not re.search(r'(?:0x)?62\s+(?:0x)?24\s+(?:0x)?3[fF]\s+(?:0x)?0?1\b', readback):
                return 'pending'
            return 'enabled'
        except (Stop, OSError):
            return 'pending'

    def rollback(self, stock=False, report=True):
        self.verify_owned(require_current=not stock, verify_payload=False)
        current = None if stock else self.current()
        desktop_cleanup = None
        if stock:
            source = None
        else:
            pointer = os.path.join(self.home, 'previous')
            if not os.path.isfile(pointer):
                raise Stop('No previous HMI+ release; use Restore stock startup')
            name = text(regular(pointer)).strip()
            if not re.match(r'^[A-Za-z0-9-]{1,80}$', name):
                raise Stop('Invalid previous release')
            source = os.path.join(self.home, 'releases', name)
            verify(source, load(os.path.join(source, 'installed.json'))['files'])
        transaction = self.snapshot(source, 'restore-'+str(int(time.time()*1000)))
        try:
            if stock:
                try:
                    desktop_cleanup = self.cleanup_desktop(strict=not report)
                except Exception as error:
                    if not report:
                        raise
                    print('HMI+: saved desktop cleanup unavailable: '+str(error), file=sys.stderr)
                    desktop_cleanup = 'unavailable'
                # Recover the initial audio state, not a later update's baseline.
                first = load(os.path.join(self.home, 'first-audio.json'))
                if load(os.path.join(self.home,'owner.json')).get('audio_managed',True):
                    if first['existed']:
                        self.apply_audio(os.path.join(self.home, 'first-audio.xml'))
                    elif os.path.isfile(self.p(AUDIO)):
                        os.unlink(self.p(AUDIO))
                hook = text(self.p(HOOK))
                block = self.owned_hook_block(hook)
                atomic(self.p(HOOK), hook.replace(block, '', 1) if block else hook)
                atomic(self.p(ENTRY), read(os.path.join(self.home, 'stock/runHMI.sh')), 0o755)
                pointer = os.path.join(self.home, 'current')
                if os.path.lexists(pointer):
                    os.unlink(regular(pointer))
                LifecycleSounds(self).restore_for_stock()
            else:
                previous=load(os.path.join(source,'installed.json'))
                if previous.get('audio_enabled',True):
                    self.apply_audio(os.path.join(source,'audio.xml'))
                elif load(os.path.join(current,'installed.json')).get('audio_enabled',True):
                    before=load(os.path.join(source,'audio-before.json'))
                    if before['existed']:self.apply_audio(os.path.join(source,'audio-before.xml'))
                    elif os.path.isfile(self.p(AUDIO)):os.unlink(self.p(AUDIO))
                atomic(os.path.join(self.home, 'previous'), os.path.basename(current)+'\n')
                atomic(os.path.join(self.home, 'current'), os.path.basename(source)+'\n')
            self.label(self.p(ENTRY), execute='hmi::app')
            self.runner(['sync'])
            save(os.path.join(self.home, 'journal.json'), dict(state='complete', backup=transaction))
        except BaseException:
            self.recover()
            if stock and desktop_cleanup == 'done':
                self.cancel_desktop_cleanup()
            raise
        if report:
            details = {'desktop_cleanup': desktop_cleanup} if stock else {}
            message = 'Stock startup restored. Reboot normally.' if stock else 'Previous HMI+ release selected. Reboot normally.'
            if stock and desktop_cleanup != 'done':
                message += ' Saved desktop cleanup could not be verified.'
            return self.emit('complete', message, message_id='stock' if stock else 'rollback', reboot='required', **details)
        return desktop_cleanup

    def desktop_cleanup_supported(self):
        selection = self.p('/run/hmiplus/release')
        if not os.path.isfile(selection) or os.path.islink(selection):
            return False
        release = text(regular(selection)).strip()
        name = os.path.basename(release)
        if not re.match(r'^[A-Za-z0-9-]{1,80}$', name) or release != os.path.join(self.home, 'releases', name):
            return False
        gate = self.p('/run/hmiplus/boot-health.gate')
        if os.path.isfile(gate) and not os.path.islink(gate) and text(gate).strip() == 'oem '+release:
            return False
        try:
            module = 'hmi/modules/tile-runtime.jar'
            path = regular(os.path.join(release, module))
            inventory = load(os.path.join(release, 'installed.json'))['files']
            if inventory.get(module) != digest(path):
                return False
            with zipfile.ZipFile(path) as jar:
                return 'moi3/performance/DesktopCleanup.class' in jar.namelist()
        except (Stop, IOError, OSError, ValueError, KeyError, zipfile.BadZipfile):
            return False

    def cancel_desktop_cleanup(self):
        request = self.p('/run/hmiplus/desktop-cleanup.request')
        if os.path.isfile(request) and not os.path.islink(request):
            os.unlink(request)

    def cleanup_desktop(self, strict):
        # Older releases and a factory-only recovery boot have no live cleanup service.
        if not self.desktop_cleanup_supported():
            return 'unavailable'
        folder = self.p('/run/hmiplus/requests')
        mkdir(folder)
        self.label(folder)
        os.chmod(folder, 0o733)
        token = uuid.uuid4().hex
        request = self.p('/run/hmiplus/desktop-cleanup.request')
        result = os.path.join(folder, 'desktop-cleanup-'+token+'.result')
        success = False
        try:
            atomic(request, token+'\n')
            self.label(request)
            deadline = time.time()+60
            while time.time()<deadline:
                if os.path.lexists(result):
                    if os.path.getsize(regular(result)) <= 32 and text(result).strip() == 'done':
                        success = True
                        return 'done'
                    break
                time.sleep(0.5)
            if strict:
                raise Stop('Factory desktop cleanup was not confirmed. HMI+ remains installed; retry when the HMI is ready.')
            return 'unavailable'
        finally:
            # Keep the successful request through the reboot to prevent the extender recreating page three.
            if not success:
                self.cancel_desktop_cleanup()
            if os.path.isfile(result) and not os.path.islink(result):
                os.unlink(result)

    def owns_signal_profile(self, owner):
        profile = self.p(SIGNAL_PROFILE)
        if 'signal_profile_owned' in owner or not os.path.isfile(profile) or os.path.islink(profile):
            return owner.get('signal_profile_owned', False)
        # Older owners did not track the shared profile path. An unmodified copy
        # can still be attributed to a release using its installed inventory.
        expected = digest(profile)
        for release in glob.glob(os.path.join(self.home, 'releases', '*')):
            if not os.path.isdir(release) or os.path.islink(release):
                continue
            try:
                inventory = load(os.path.join(release, 'installed.json'))['files']
            except (Stop, IOError, ValueError, KeyError):
                continue
            if inventory.get('hmi/moi3-signal-test.conf') == expected:
                return True
        return False

    def uninstall(self, reinstall=False):
        marker = self.p(UNINSTALL)
        boot = text(regular(self.p('/proc/sys/kernel/random/boot_id'))).strip()
        if not boot:
            raise Stop('Missing boot ID')
        for directory in ('/vw',) + UNINSTALL_DIRS:
            path = self.p(directory)
            if os.path.lexists(path) and (os.path.islink(path) or not os.path.isdir(path)):
                raise Stop('Unexpected uninstall path: ' + directory)
        if os.path.lexists(self.p('/vw/moi3-hmi-persistent')):
            raise Stop('A separate HMI+ installation is present')
        hook = text(regular(self.p(HOOK)))
        block = self.owned_hook_block(hook)
        if re.search(r'MOI3.*BOOT|HMI\+.*BOOT', hook.replace(block, '', 1) if block else hook):
            raise Stop('Another HMI+ boot hook is present')
        if not os.path.lexists(marker):
            if reinstall:
                raise Stop('Uninstall marker changed. Start the USB install again.')
            self.verify_owned(require_current=False, verify_payload=False)
            owner = load(os.path.join(self.home, 'owner.json'))
            record = dict(boot=boot, stock_entry=owner['stock_entry_sha256'],
                          signal_profile=self.owns_signal_profile(owner))
            record['desktop_cleanup'] = self.rollback(stock=True, report=False)
            save(marker, record)
        else:
            record = load(marker)
        if record['boot'] == boot:
            if reinstall:
                raise Stop('Uninstall pending. Reboot fully before reinstalling HMI+.')
            LifecycleSounds(self).restore_for_stock()
            message = 'Stock startup restored. Reboot fully, then run uninstall from USB to remove HMI+ files.'
            if record.get('desktop_cleanup') != 'done':
                message += ' Saved desktop cleanup could not be verified.'
            return self.emit('complete', message, message_id='uninstallReboot', reboot='required', desktop_cleanup=record.get('desktop_cleanup','unavailable'))
        if (digest(regular(self.p(ENTRY))) != record['stock_entry'] or BEGIN in hook or END in hook
                or os.path.lexists(self.p('/run/hmiplus/release'))):
            raise Stop('Stock startup is required before removing HMI+ files')
        profile = self.p(SIGNAL_PROFILE)
        if record['signal_profile'] and os.path.lexists(profile):
            regular(profile)
        if reinstall:
            self.ensure_vw_writable()
        # Verify the original files before deleting the managed sound storage.
        LifecycleSounds(self).restore_for_stock()
        for directory in UNINSTALL_DIRS:
            path = self.p(directory)
            if os.path.isdir(path):
                shutil.rmtree(path)
        if record['signal_profile'] and os.path.lexists(profile):
            os.unlink(regular(profile))
        sync_directory(self.p('/vw'))
        os.unlink(marker)
        sync_directory(self.p('/vw'))
        if not reinstall:
            message = 'Uninstall complete. HMI+ releases, settings, logs and backups removed.'
            if record.get('desktop_cleanup') != 'done':
                message += ' Saved desktop cleanup could not be verified.'
            return self.emit('complete', message, message_id='uninstalled', desktop_cleanup=record.get('desktop_cleanup','unavailable'))

    def boot_select(self):
        journal = os.path.join(self.home, 'journal.json')
        if os.path.isfile(journal) and load(journal).get('state') == 'pending':
            self.ensure_vw_writable()
        self.recover()
        runtime = self.p('/run/hmiplus')
        mkdir(runtime)
        self.label(runtime)
        path = os.path.join(runtime, 'release')
        if not os.path.exists(path):
            selected = self.current()
            if selected:
                verify(selected, load(os.path.join(selected, 'installed.json'))['files'])
                atomic(path, selected+'\n')
                self.label(path)

    def recovery_gate(self, release):
        name = os.path.basename(release)
        if (not re.match(r'^[A-Za-z0-9-]{1,80}$', name) or
                release != os.path.join(self.home, 'releases', name) or
                os.path.islink(release) or not os.path.isdir(release)):
            raise Stop('Invalid HMI+ boot release')
        runtime = self.p('/run/hmiplus')
        if text(regular(os.path.join(runtime, 'release'))).strip() != release:
            raise Stop('HMI+ boot release is no longer selected')
        return os.path.join(runtime, 'boot-health.gate')

    def usb_recovery_scan(self):
        """Return (mounted USB seen, valid marker seen); never trust a loose file."""
        try:
            rows = read(self.p('/proc/mounts')).decode('utf-8', 'replace').splitlines()
        except (IOError, OSError) as error:
            raise Stop('Cannot inspect USB mounts: ' + str(error))
        mounts = {}
        for row in rows:
            fields = row.split()
            if len(fields) >= 4:
                mounts.setdefault(fields[1], []).append(fields)
        mounted = False
        for part in glob.glob(self.p('/tmp/USB/PORT*/PART*')):
            relative = part[len(self.root):].replace('\\', '/') if self.root else part
            if not re.match(r'^/tmp/USB/PORT[0-9]+/PART[0-9]+$', relative):
                continue
            entries = mounts.get(relative, [])
            if not entries:
                continue
            mounted = True
            if any(os.path.islink(self.p(prefix)) for prefix in
                   ('/tmp', '/tmp/USB', os.path.dirname(relative), relative)):
                continue
            if len(entries) != 1 or not os.path.isdir(part):
                continue
            source, _, filesystem, options = entries[0][:4]
            if (not re.match(r'^/dev/(?:block/)?sd[a-z]{1,2}[0-9]{1,2}$', source) or
                    filesystem not in ('vfat', 'exfat', 'ntfs', 'ntfs3', 'fuseblk') or
                    'bind' in options.split(',')):
                continue
            marker = os.path.join(part, USB_RECOVERY_MARKER)
            if not os.path.lexists(marker):
                continue
            if os.path.islink(marker):
                continue
            try:
                fd = os.open(marker, os.O_RDONLY | getattr(os, 'O_NOFOLLOW', 0))
                try:
                    info = os.fstat(fd)
                    if not stat.S_ISREG(info.st_mode) or info.st_size > 32:
                        continue
                    value = os.read(fd, 33)
                finally:
                    os.close(fd)
            except (IOError, OSError) as error:
                raise Stop('Cannot inspect USB recovery marker: ' + str(error))
            if value in USB_RECOVERY_CONTENT:
                return True, True
        return mounted, False

    def usb_storage_present(self):
        # A normal boot without an inserted USB must not wait for mount discovery.
        return any(os.path.exists(path) for path in glob.glob(self.p('/sys/class/block/sd*')))

    def boot_usb_recovery(self, release, carplay_preflight=False):
        """Check the deliberate USB marker and publish only this launch's selection."""
        gate = self.recovery_gate(release)
        atomic(gate, 'pending '+release+'\n')
        marker = False
        try:
            mounted, marker = self.usb_recovery_scan()
            if not mounted and not marker and self.usb_storage_present():
                for _ in range(12):
                    time.sleep(1)
                    mounted, marker = self.usb_recovery_scan()
                    if mounted or marker:
                        break
            LifecycleSounds(self).prepare_boot(marker)
        finally:
            atomic(gate, ('oem ' if marker else 'allow ')+release+'\n')
        if carplay_preflight and not marker:
            atomic(os.path.join(os.path.dirname(gate), 'carplay-recovery.ok'), release+'\n')
        return marker

    def preview(self, package):
        self.preflight(package)
        self.ensure_vw_writable()
        self.audio_plan()
        current = self.current()
        installed = load(os.path.join(current, 'installed.json'))['release'] if current else 'stock'
        # Fully validate custom modules as well as the bundled set before offering install.
        staged = self.stage(package)
        target = self.support['main_sha256']
        reference = self.reference(package) if self.needs_launcher_adaptation() else None
        def module_hashes(directory):
            if not directory:
                return {}
            return dict((module_id(path, target, reference), digest(path)) for path in glob.glob(os.path.join(directory, 'hmi/modules/*.jar')))
        old, new = module_hashes(current), module_hashes(staged)
        added = ', '.join(sorted(set(new)-set(old))) or 'none'
        replaced = ', '.join(sorted(name for name in set(old).intersection(new) if old[name] != new[name])) or 'none'
        save(self.p('/run/hmiplus/preview.json'), dict(fingerprint=self.usb_fingerprint(), usb=self.usb))
        staged_meta=load(os.path.join(staged,'installed.json'))
        return self.emit('ready', 'Added: '+added+'; replaced: '+replaced, message_id='preview', installed=installed, release=package['release'], added=added, replaced=replaced,
                         audio='enabled' if staged_meta.get('audio_enabled',True) else 'skipped: '+staged_meta.get('audio_reason','unsupported table'))

    def usb_fingerprint(self):
        value = dict(package=digest(os.path.join(self.usb, 'package.json')))
        for directory in ('modules', 'esd'):
            value[directory] = files(os.path.join(self.usb, directory))
        return hashlib.sha256(json.dumps(value, sort_keys=True).encode('utf-8')).hexdigest()

    def reboot(self, **details):
        status = self.p('/run/hmiplus/status.json')
        pending = load(status) if os.path.isfile(status) and not os.path.islink(status) else {}
        if pending.get('reboot') != 'required':
            raise Stop('No HMI+ reboot is required')
        if pending.get('state') == 'rebooting':
            return
        result = self.emit('rebooting', 'Restarting the head unit now.', message_id='rebooting', **details)
        self.runner(['systemctl', 'reboot'])
        return result

    def run(self, action, supplied=None, require_preview=False, restart=False):
        if action not in ACTIONS:
            raise Stop('Unsupported HMI+ action')
        mkdir(self.p('/run/hmiplus'))
        self.usb = None
        if supplied:
            self.usb_root(supplied)
        import fcntl
        lock = open(self.p('/run/hmiplus/install.lock'), 'a')
        try:
            try:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except IOError:
                raise Stop('Another HMI+ operation is running')
            if action == 'reboot':
                return self.reboot()
            if self.request_id is not None:
                details = dict(progress=0) if action == 'install' else {}
                self.emit('checking', 'Working on HMI+ request', message_id='working', **details)
            pending_uninstall = os.path.lexists(self.p(UNINSTALL))
            if pending_uninstall and action not in ('install', 'uninstall', 'diagnostics'):
                raise Stop('Uninstall pending. Reboot fully, then run uninstall from USB.')
            journal = os.path.join(self.home, 'journal.json')
            if not pending_uninstall and os.path.isfile(journal) and load(journal).get('state') == 'pending':
                self.ensure_vw_writable()
            if not pending_uninstall:
                self.recover()
            if action in ('install', 'preview'):
                package = self.package(supplied)
                if action == 'install' and require_preview:
                    preview = load(self.p('/run/hmiplus/preview.json'))
                    if preview != dict(fingerprint=self.usb_fingerprint(), usb=self.usb):
                        raise Stop('USB contents changed. Check the update again before installing.')
                if action == 'install' and pending_uninstall:
                    # The verified USB package can finish the previous uninstall after a stock reboot.
                    self.uninstall(reinstall=True)
                if action == 'install':
                    return self.install(package, restart=restart)
                return self.preview(package)
            if not supplied:
                if action == 'diagnostics':
                    self.usb_root()
                else:
                    try:
                        self.usb_root()
                    except Stop:
                        pass
            if action in ('rollback', 'restore-stock'):
                self.ensure_vw_writable()
                return self.rollback(action == 'restore-stock')
            if action == 'uninstall':
                self.ensure_vw_writable()
                return self.uninstall()
            return self.diagnostics()
        finally:
            lock.close()

    def ssh_status(self, state, request_id=''):
        path = self.p('/run/hmiplus/ssh.properties')
        try:
            atomic(path, 'state=%s\nid=%s\n' % (state, request_id))
            self.label(path)
        except (Stop, IOError, OSError) as error:
            print('HMI+: SSH status unavailable: ' + str(error), file=sys.stderr)

    def start_ssh(self, request_id):
        try:
            state = self.runner(['systemctl', 'show', '-p', 'ActiveState', SSH_UNIT], timeout=3).strip()
            if state == 'ActiveState=active':
                result = 'started'
            else:
                key = next((path for path in SSH_HOST_KEYS if os.path.isfile(self.p(path))), None)
                if key is None:
                    result = 'missingKey'
                else:
                    if state == 'ActiveState=failed':
                        self.runner(['systemctl', 'reset-failed', SSH_UNIT], timeout=3)
                    # Dropbear binds before forking, so the systemd start job
                    # reports a missing address, occupied port, or invalid key.
                    self.runner(['systemd-run', '--unit='+SSH_UNIT, '--service-type=forking',
                                 '/usr/sbin/dropbear', '-E', '-s', '-j', '-k', '-p', SSH_ENDPOINT,
                                 '-P', SSH_PID_FILE, '-r', key], timeout=8)
                    self.runner(['systemctl', 'is-active', SSH_UNIT], timeout=3)
                    result = 'started'
        except (Stop, IOError, OSError) as error:
            print('HMI+: SSH start failed: ' + str(error), file=sys.stderr)
            result = 'failed'
        self.ssh_status(result, request_id)

    def diagnostics(self):
        output = os.path.join(self.usb, 'logs', time.strftime('%Y%m%d-%H%M%S'))
        mkdir(output)
        sources = [self.p('/run/hmiplus/status.properties'), self.p('/run/moi3-extensions-session/discovery-report.txt'),
                   self.p('/vw/moi3-aa-cluster/boot-runtime.log'), self.p('/tmp/moi3-aa-cluster/guard.status'),
                    self.p('/tmp/moi3-aa-cluster/transport.status'), self.p('/run/hmiplus-boot.log'),
                    self.p(HOME+'/logs/boot.log'), self.p(HOME+'/logs/result.txt'),
                    self.p('/run/hmiplus/boot-health.gate'), self.p('/run/hmiplus-carplay/ready'),
                    self.p('/tmp/moi3-aa-cluster/guard.log'),
                    self.p('/tmp/moi3-aa-cluster/cluster-live.log')]
        current = self.current()
        for path in sources:
            if os.path.isfile(path) and not os.path.islink(path):
                atomic(os.path.join(output, os.path.basename(path)), read(path)[-256*1024:])
        if current:
            shutil.copyfile(os.path.join(current, 'installed.json'), os.path.join(output, 'installed.json'))
        return self.emit('complete', 'HMI+ diagnostics saved to USB', message_id='diagnostics')


def handle_request(device, action, request_id):
    if action == SSH_ACTION:
        device.start_ssh(request_id)
        return
    device.request_id = request_id
    try:
        install = action == 'install'
        return device.run(action, require_preview=install, restart=install)
    except Exception as error:
        return device.emit('error', str(error))
    finally:
        device.request_id = None


def canonical_sound(data):
    """Accept only bounded 48 kHz, stereo, 16-bit PCM and write a canonical WAV."""
    import io
    import struct
    import wave
    try:
        if (len(data) < 44 or len(data) > SOUND_MAX_BYTES or data[:4] != b'RIFF' or
                data[8:12] != b'WAVE' or struct.unpack('<I', data[4:8])[0] != len(data)-8):
            raise SoundError('invalid')
        source = wave.open(io.BytesIO(data), 'rb')
        try:
            frames = source.getnframes()
            if (source.getnchannels(), source.getsampwidth(), source.getframerate(), source.getcomptype()) != (2, 2, 48000, 'NONE') or not 0 < frames <= SOUND_MAX_FRAMES:
                raise SoundError('invalid')
            pcm = source.readframes(frames)
            if len(pcm) != frames*4:
                raise SoundError('invalid')
        finally:
            source.close()
        result = io.BytesIO()
        output = wave.open(result, 'wb')
        output.setparams((2, 2, 48000, frames, 'NONE', 'not compressed'))
        output.writeframes(pcm)
        output.close()
        return result.getvalue()
    except (EOFError, IOError, ValueError, struct.error, wave.Error):
        raise SoundError('invalid')


class LifecycleSounds(object):
    """Owned, reversible bind mounts over the two verified factory wavefiles."""
    def __init__(self, device):
        self.device = device
        self.folder = os.path.join(device.home, 'lifecycle-sounds')

    def target(self, kind):
        return self.device.p('/lge/app_ro/audiomgnt/wavefiles/' + SOUND_FILES[kind][0])

    def pointer(self, kind):
        return os.path.join(self.folder, kind+'.selected')

    def stored(self, kind, fingerprint):
        return os.path.join(self.folder, kind+'-'+fingerprint+'.wav')

    def lock(self):
        import fcntl
        mkdir(self.device.p('/run/hmiplus'))
        stream = open(self.device.p('/run/hmiplus/lifecycle-sounds.lock'), 'a')
        try:
            fcntl.flock(stream, fcntl.LOCK_EX | fcntl.LOCK_NB)
            return stream
        except IOError:
            stream.close()
            raise SoundError('busy')

    def check_folder(self, create=False):
        if create:
            self.device.ensure_vw_writable()
            mkdir(self.folder)
            os.chmod(self.folder, 0o700)
        if os.path.lexists(self.folder) and (os.path.islink(self.folder) or not os.path.isdir(self.folder)):
            raise SoundError('unavailable')

    def selected(self, kind):
        path = self.pointer(kind)
        if not os.path.lexists(path):
            return None
        fingerprint = text(regular(path)).strip()
        if fingerprint == 'factory':
            return None
        if not re.match(r'^[a-f0-9]{64}$', fingerprint):
            raise SoundError('unavailable')
        source = self.stored(kind, fingerprint)
        if digest(regular(source)) != fingerprint:
            raise SoundError('unavailable')
        return source

    def mounts(self, kind):
        target = '/lge/app_ro/audiomgnt/wavefiles/'+SOUND_FILES[kind][0]
        rows = text(self.device.p('/proc/self/mountinfo')).splitlines()
        return [row.split() for row in rows if len(row.split()) >= 7 and row.split()[4] == target]

    def factory(self, kind):
        if digest(regular(self.target(kind))) != SOUND_FILES[kind][1]:
            raise SoundError('unavailable')

    def active(self, kind):
        mounts = self.mounts(kind)
        if not mounts:
            self.factory(kind)
            return None
        if len(mounts) != 1:
            raise SoundError('unavailable')
        self.check_folder()
        for path in glob.glob(self.stored(kind, '*')):
            match = re.match(r'^'+kind+r'-([a-f0-9]{64})\.wav$', os.path.basename(path))
            if match and not os.path.islink(path) and os.path.isfile(path) and os.path.samefile(path, self.target(kind)):
                return path
        raise SoundError('unavailable')

    def bind(self, kind, source):
        self.factory(kind)
        if source != self.stored(kind, digest(regular(source))):
            raise SoundError('unavailable')
        target = self.target(kind)
        try:
            self.device.runner(['mount', '--bind', source, target], timeout=3)
            self.device.runner(['mount', '-o', 'remount,bind,ro', target], timeout=3)
            mounts = self.mounts(kind)
            if len(mounts) != 1 or 'ro' not in mounts[0][5].split(',') or self.active(kind) != source:
                raise SoundError('unavailable')
        except Exception:
            if self.active(kind) == source:
                self.device.runner(['umount', target], timeout=3)
            raise

    def switch(self, kind, desired):
        previous = self.active(kind)
        if previous == desired:
            if previous and 'ro' not in self.mounts(kind)[0][5].split(','):
                self.device.runner(['mount', '-o', 'remount,bind,ro', self.target(kind)], timeout=3)
                if 'ro' not in self.mounts(kind)[0][5].split(','):
                    raise SoundError('unavailable')
            return
        try:
            if previous:
                self.device.runner(['umount', self.target(kind)], timeout=3)
            self.factory(kind)
            if desired:
                self.bind(kind, desired)
        except Exception:
            if previous and not self.mounts(kind):
                self.bind(kind, previous)
            raise

    def prepare_boot(self, stock=False):
        if not os.path.lexists(self.folder):
            return
        try:
            with self.lock():
                self.check_folder()
                # The selected release for this boot can outlive a stock restore.
                # Recheck the persistent selection while the sound lock is held.
                stock = stock or not os.path.isfile(os.path.join(self.device.home, 'current')) or os.path.lexists(self.device.p(UNINSTALL))
                for kind in sorted(SOUND_FILES):
                    try:
                        try:
                            desired = None if stock else self.selected(kind)
                        except (Stop, IOError, OSError):
                            self.switch(kind, None)
                            raise
                        self.switch(kind, desired)
                    except Exception as error:
                        print('HMI+: lifecycle sound '+kind+' unavailable: '+str(error), file=sys.stderr)
        except Exception as error:
            print('HMI+: lifecycle sounds unavailable: '+str(error), file=sys.stderr)

    def restore_for_stock(self):
        """Strict restoration for stock startup and both uninstall stages."""
        if not os.path.lexists(self.folder):
            return
        with self.lock():
            self.check_folder()
            for kind in sorted(SOUND_FILES):
                managed = os.path.lexists(self.pointer(kind)) or bool(glob.glob(self.stored(kind, '*')))
                if not managed:
                    continue
                try:
                    if self.mounts(kind):
                        self.switch(kind, None)
                    self.factory(kind)
                    if self.mounts(kind):
                        raise SoundError('unavailable')
                except Exception as error:
                    raise Stop('Cannot restore factory '+kind+' sound: '+str(error))

    def usb_sound_paths(self, kind, exporting=False):
        paths = []
        for row in text(self.device.p('/proc/mounts')).splitlines():
            fields = row.split()
            if len(fields) < 4:
                continue
            source, part, filesystem, options = fields[:4]
            if (not re.match(r'^/dev/(?:block/)?sd[a-z]{1,2}[0-9]{1,2}$', source) or
                    not re.match(r'^/tmp/USB/PORT[0-9]+/PART[0-9]+$', part) or
                    filesystem not in ('vfat', 'exfat', 'ntfs', 'ntfs3', 'fuseblk') or 'bind' in options.split(',') or
                    exporting and 'rw' not in options.split(',')):
                continue
            package_folder = os.path.join(self.device.p(part), 'HMI+')
            folder = os.path.join(package_folder, 'Sounds')
            path = os.path.join(folder, kind+'.wav')
            if (any(os.path.islink(self.device.p(prefix)) for prefix in ('/tmp', '/tmp/USB', os.path.dirname(part), part))
                    or os.path.islink(package_folder) or os.path.islink(folder)):
                continue
            if exporting or os.path.lexists(path):
                paths.append(path)
        if len(paths) != 1:
            raise SoundError('missing' if not paths else 'multiple')
        if os.path.lexists(paths[0]) and (os.path.islink(paths[0]) or not os.path.isfile(paths[0])):
            raise SoundError('invalid')
        return paths[0]

    def usb_sound(self, kind):
        path = self.usb_sound_paths(kind)
        fd = os.open(path, os.O_RDONLY | getattr(os, 'O_NONBLOCK', 0) | getattr(os, 'O_NOFOLLOW', 0))
        with os.fdopen(fd, 'rb') as stream:
            info = os.fstat(stream.fileno())
            if not stat.S_ISREG(info.st_mode) or info.st_size > SOUND_MAX_BYTES:
                raise SoundError('invalid')
            return canonical_sound(stream.read(SOUND_MAX_BYTES+1))

    def export(self, kind):
        source = self.active(kind) or self.target(kind)
        if self.selected(kind) != (source if source != self.target(kind) else None):
            raise SoundError('unavailable')
        fd = os.open(source, os.O_RDONLY | getattr(os, 'O_NOFOLLOW', 0))
        with os.fdopen(fd, 'rb') as stream:
            info = os.fstat(stream.fileno())
            if not stat.S_ISREG(info.st_mode) or info.st_size > SOUND_MAX_BYTES:
                raise SoundError('invalid')
            data = canonical_sound(stream.read(SOUND_MAX_BYTES+1))
        path = self.usb_sound_paths(kind, exporting=True)
        folder = os.path.dirname(path)
        if not os.path.isdir(folder):
            if not os.path.isdir(os.path.dirname(folder)) or os.path.lexists(folder):
                raise SoundError('missing')
            os.mkdir(folder)
        fd, temporary = tempfile.mkstemp(prefix='.hmiplus-sound-', dir=folder)
        try:
            with os.fdopen(fd, 'wb') as stream:
                stream.write(data)
                stream.flush()
                os.fsync(stream.fileno())
            if os.path.lexists(path) and (os.path.islink(path) or not os.path.isfile(path)):
                raise SoundError('invalid')
            os.rename(temporary, path)
            sync_directory(folder)
        finally:
            if os.path.exists(temporary):
                os.unlink(temporary)

    def stage(self, kind):
        data = self.usb_sound(kind)
        fingerprint = hashlib.sha256(data).hexdigest()
        path = self.stored(kind, fingerprint)
        if not os.path.lexists(path):
            atomic(path, data, 0o444)
        if digest(regular(path)) != fingerprint:
            raise SoundError('unavailable')
        if not os.path.samefile(self.target(kind), path):
            try:
                copy_xattrs(self.target(kind), path)
            except Exception:
                os.unlink(path)
                raise
        return path

    def select(self, kind, importing):
        self.check_folder(create=True)
        previous = self.active(kind)
        desired = self.stage(kind) if importing else None
        self.switch(kind, desired)
        try:
            fingerprint = digest(desired) if desired else 'factory'
            atomic(self.pointer(kind), fingerprint+'\n', 0o600)
        except Exception:
            # Atomic replacement can fail after rename (e.g. directory fsync).
            # Keep the effective overlay aligned with the visible selection and
            # retain both files until a later successful commit.
            try:
                committed = self.selected(kind) == desired
            except (Stop, IOError, OSError):
                committed = False
            if not committed:
                self.switch(kind, previous)
            raise
        for path in glob.glob(self.stored(kind, '*')):
            if path != desired and re.match(r'^'+kind+r'-[a-f0-9]{64}\.wav$', os.path.basename(path)) and not os.path.islink(path):
                try:
                    os.unlink(path)
                except OSError as error:
                    print('HMI+: old lifecycle sound cleanup: '+str(error), file=sys.stderr)

    def report(self, request_id='', kind='', error='', result=''):
        record = {'request_id': request_id, 'kind': kind, 'error': error, 'result': result}
        for name in sorted(SOUND_FILES):
            try:
                record[name] = 'custom' if self.active(name) else 'factory'
            except Exception:
                record[name] = 'unavailable'
        path = self.device.p('/run/hmiplus/lifecycle-sounds.properties')
        atomic(path, ''.join('%s=%s\n' % item for item in sorted(record.items())))
        self.device.label(path)

    def request(self, action, request_id):
        _, operation, kind = action.split('-')
        error = ''
        try:
            import fcntl
            with open(self.device.p('/run/hmiplus/install.lock'), 'a') as install:
                try:
                    fcntl.flock(install, fcntl.LOCK_EX | fcntl.LOCK_NB)
                except IOError:
                    raise SoundError('busy')
                with self.lock():
                    if self.device.current() != text(regular(self.device.p('/run/hmiplus/release'))).strip():
                        raise SoundError('unavailable')
                    if operation == 'export':
                        self.export(kind)
                    else:
                        self.select(kind, operation == 'import')
        except Exception as failure:
            error = failure.code if isinstance(failure, SoundError) else 'failed'
            print('HMI+: lifecycle sound '+action+': '+str(failure), file=sys.stderr)
        self.report(request_id, kind, error, 'exported' if operation == 'export' and not error else '')


def validate_startscreen_png(data, width, height):
    """Check a complete, bounded RGB/RGBA PNG before replacing an early-boot image."""
    import struct
    import zlib
    if not data.startswith(b'\x89PNG\r\n\x1a\n') or len(data) > STARTSCREEN_MAX_BYTES:
        raise Stop('Invalid start screen PNG')
    offset, channels, parts = 8, 0, []
    ended = False
    while offset + 12 <= len(data):
        length = struct.unpack_from('>I', data, offset)[0]
        end = offset + length + 12
        if end > len(data):
            raise Stop('Truncated start screen PNG')
        name, payload = data[offset+4:offset+8], data[offset+8:end-4]
        if zlib.crc32(name + payload) & 0xffffffff != struct.unpack_from('>I', data, end-4)[0]:
            raise Stop('Invalid start screen PNG checksum')
        if offset == 8:
            if name != b'IHDR' or length != 13:
                raise Stop('Invalid start screen PNG header')
            w, h, depth, colour, compression, filtering, interlace = struct.unpack('>IIBBBBB', payload)
            if (w, h) != (width, height) or depth != 8 or colour not in (2, 6) or compression or filtering or interlace:
                raise Stop('Use a non-interlaced 8-bit RGB or RGBA PNG at the original resolution')
            channels = 3 if colour == 2 else 4
        elif name == b'IDAT':
            parts.append(payload)
        elif name == b'IEND' and length == 0:
            ended = end == len(data)
            break
        elif name == b'IHDR' or (name[:1].isupper() and name != b'PLTE'):
            raise Stop('Unsupported start screen PNG chunk')
        offset = end
    if not ended or not parts or not channels:
        raise Stop('Incomplete start screen PNG')
    stride = width * channels + 1
    expected = stride * height
    try:
        decoder = zlib.decompressobj()
        # A sentinel also verifies end-of-stream on Python 2.7, which has no eof property.
        pixels = decoder.decompress(b''.join(parts) + b'END', expected + 1)
        if len(pixels) != expected or decoder.unconsumed_tail or decoder.unused_data != b'END':
            raise Stop('Invalid start screen PNG pixel data')
        if any(value > 4 for value in bytearray(pixels[::stride])):
            raise Stop('Invalid start screen PNG row filter')
    except zlib.error:
        raise Stop('Invalid start screen PNG compression')


class AssetTransferError(Stop):
    def __init__(self, code, detail=None):
        self.code = code
        Stop.__init__(self, detail or code)


class AssetTransfer(object):
    """Shared, mounted-USB request and path handling for both asset folders."""
    def __init__(self, device):
        self.device = device
        self.root = device.p(self.root_path)

    def usb_folder(self, importing):
        mounts = {}
        for row in text(self.device.p('/proc/mounts')).splitlines():
            fields = row.split()
            if len(fields) >= 4 and re.match(r'^/tmp/USB/PORT[0-9]+/PART[0-9]+$', fields[1]):
                mounts.setdefault(fields[1], []).append(fields)
        folders = []
        for part, entries in mounts.items():
            if len(entries) != 1:
                continue
            source, _, filesystem, options = entries[0][:4]
            if (not re.match(r'^/dev/(?:block/)?sd[a-z]{1,2}[0-9]{1,2}$', source) or
                    filesystem not in ('vfat', 'exfat', 'ntfs', 'ntfs3', 'fuseblk', 'ext2', 'ext3', 'ext4') or
                    'bind' in options.split(',') or (not importing and 'rw' not in options.split(','))):
                continue
            prefixes = ('/tmp', '/tmp/USB', os.path.dirname(part), part)
            if any(not os.path.isdir(self.device.p(prefix)) or os.path.islink(self.device.p(prefix)) for prefix in prefixes):
                continue
            folder = os.path.join(self.device.p(part), 'HMI+', self.folder_name)
            if os.path.islink(folder) or os.path.islink(os.path.dirname(folder)):
                continue
            if not importing or os.path.isdir(folder):
                folders.append(folder)
        if len(folders) != 1:
            raise AssetTransferError('missing' if not folders else 'multiple')
        return folders[0]

    def asset_path(self, folder, relative, create=False):
        parts = relative.split('/')
        return os.path.join(self.asset_directory(folder, '/'.join(parts[:-1]), create), parts[-1])

    def asset_directory(self, folder, relative, create=False):
        directory = folder
        if create:
            mkdir(os.path.dirname(folder))
        for part in [''] + (relative.split('/') if relative else []):
            directory = os.path.join(directory, part) if part else directory
            if create:
                mkdir(directory)
            elif not os.path.isdir(directory) or os.path.islink(directory):
                raise AssetTransferError('invalid')
        return directory

    def report(self, request_id='', action='', result='ready', done=None, total=None):
        path = self.device.p('/run/hmiplus/'+self.prefix+'.properties')
        value = 'request_id=%s\naction=%s\nresult=%s\n' % (request_id, action, result)
        if done is not None and total is not None:
            value += 'done=%d\ntotal=%d\n' % (done, total)
        if result == 'working':
            value += 'worker_pid=%d\n' % os.getpid()
        atomic(path, value)
        self.device.label(path)

    def progress(self, done, total):
        """Publish bounded file counts while retaining the same request identity."""
        request_id = getattr(self, '_progress_id', '')
        if not request_id:
            return
        if total > 0 and done not in (0, total) and done % max(1, total // 100) != 0:
            return
        self.report(request_id, self._progress_action, 'working', done, total)

    def request(self, action, request_id):
        result = 'exported' if action == self.actions[0] else 'imported'
        try:
            import fcntl
            with open(self.device.p('/run/hmiplus/install.lock'), 'a') as install:
                try:
                    fcntl.flock(install, fcntl.LOCK_EX | fcntl.LOCK_NB)
                except IOError:
                    raise AssetTransferError('busy')
                if not self.device.current() or self.device.current() != text(regular(self.device.p('/run/hmiplus/release'))).strip():
                    raise AssetTransferError('unavailable')
                self._progress_id, self._progress_action = request_id, action
                self.progress(0, 0)
                self.mount_options()
                files = self.inventory()
                importing = action == self.actions[1]
                folder = self.usb_folder(importing)
                if importing:
                    self.import_files(folder, files)
                else:
                    self.export(folder, files)
        except Exception as error:
            result = error.code if isinstance(error, AssetTransferError) else 'failed'
            if self.prefix == 'resources' and getattr(error, 'errno', None) == errno.ENOSPC:
                result = 'space'
            print('HMI+: asset transfer '+action+': '+str(error), file=sys.stderr)
        self._progress_id = ''
        self.report(request_id, action, result)



class Startscreens(AssetTransfer):
    """Transfer factory-named image assets on the early-mounted app_rw partition."""
    root_path = STARTSCREEN_ROOT
    folder_name = 'Startscreen'
    prefix = 'startscreen'
    actions = STARTSCREEN_ACTIONS

    def mount_options(self):
        rows = [row.split() for row in text(self.device.p('/proc/mounts')).splitlines()]
        mounts = [row for row in rows if len(row) >= 4 and row[1] == '/lge/app_rw']
        if len(mounts) != 1 or mounts[0][0] != '/dev/mmcblk0p19' or mounts[0][2] != 'ext4':
            raise Stop('Unexpected start screen partition')
        if any(len(row) >= 2 and (row[1] == STARTSCREEN_ROOT or row[1].startswith(STARTSCREEN_ROOT+'/')) for row in rows):
            raise Stop('Start screen assets have an unexpected mount')
        options = set(mounts[0][3].split(','))
        if len(options.intersection(('ro', 'rw'))) != 1:
            raise Stop('Unknown start screen partition access mode')
        return options

    def remount(self, mode):
        self.device.runner(['mount', '-o', 'remount,'+mode, '/dev/mmcblk0p19', '/lge/app_rw'], timeout=20)
        if mode not in self.mount_options():
            raise Stop('Start screen partition did not remount '+mode)

    def inventory(self):
        if not os.path.isdir(self.root) or os.path.islink(self.root):
            raise Stop('Start screen assets unavailable')
        files = {}
        for folder, directories, names in os.walk(self.root):
            if any(os.path.islink(os.path.join(folder, name)) for name in directories):
                raise Stop('Unexpected linked start screen directory')
            for name in names:
                if not name.endswith('.png'):
                    continue
                path = os.path.join(folder, name)
                relative = os.path.relpath(path, self.root).replace(os.sep, '/')
                match = re.match(r'^se/mqb37/sop2/(800X480|1280X640|1560X700)/(?:00_Style/|01_Cupra/)?(?:WELCOME_10_STEP1_(?:0[1-9]|1[0-2])\.png|01_LOGO_BEATS_(?:0[89]|1[0-2])\.png|00_black\.png)$', relative)
                if not match:
                    raise Stop('Unexpected start screen PNG path: '+relative)
                regular(path)
                files[relative] = tuple(int(value) for value in match.group(1).split('X'))
        if not files:
            raise Stop('No start screen images found')
        return files

    def image_bytes(self, path):
        fd = os.open(regular(path), os.O_RDONLY | getattr(os, 'O_NONBLOCK', 0) | getattr(os, 'O_NOFOLLOW', 0))
        with os.fdopen(fd, 'rb') as stream:
            info = os.fstat(stream.fileno())
            size = info.st_size
            if not stat.S_ISREG(info.st_mode) or not 0 < size <= STARTSCREEN_MAX_BYTES:
                raise AssetTransferError('invalid')
            data = stream.read(STARTSCREEN_MAX_BYTES+1)
            if len(data) != size:
                raise AssetTransferError('invalid')
            return data

    def export(self, folder, files):
        ordered = sorted(files)
        self.progress(0, len(ordered))
        for done, relative in enumerate(ordered, 1):
            data = self.image_bytes(self.asset_path(self.root, relative))
            atomic(self.asset_path(folder, relative, create=True), data)
            self.progress(done, len(ordered))

    def import_files(self, folder, files):
        # Stage all changed originals and validated replacements before touching app_rw.
        changed = []
        ordered = sorted(files.items())
        self.progress(0, len(ordered))
        for done, (relative, size) in enumerate(ordered, 1):
            try:
                data = self.image_bytes(self.asset_path(folder, relative))
                validate_startscreen_png(data, *size)
            except (Stop, IOError, OSError) as error:
                raise AssetTransferError('invalid', relative+': '+str(error))
            target = self.asset_path(self.root, relative)
            original = self.image_bytes(target)
            if data != original:
                changed.append((target, original, data))
            self.progress(done, len(ordered))
        if not changed:
            return
        was_readonly = 'ro' in self.mount_options()
        attempted = []
        try:
            if was_readonly:
                self.remount('rw')
            self.progress(0, len(changed))
            for done, (target, original, data) in enumerate(changed, 1):
                attempted.append((target, original))
                atomic(target, data)
                self.progress(done, len(changed))
        except Exception:
            for target, original in reversed(attempted):
                if self.image_bytes(target) != original:
                    atomic(target, original)
            raise
        finally:
            if was_readonly and 'rw' in self.mount_options():
                self.remount('ro')


def preserve_resource_metadata(source, target):
    info = os.stat(source)
    if hasattr(os, 'chown'):
        os.chown(target, info.st_uid, info.st_gid)
    os.chmod(target, stat.S_IMODE(info.st_mode))
    copy_xattrs(source, target)


def copy_resource_file(source, destination, expected=None, metadata=None):
    """Stream a large resource to a neighboring temporary file and publish it atomically."""
    if os.path.lexists(destination):
        regular(destination)
    source_fd = os.open(regular(source), os.O_RDONLY | getattr(os, 'O_NONBLOCK', 0) | getattr(os, 'O_NOFOLLOW', 0))
    with os.fdopen(source_fd, 'rb') as input_file:
        info = os.fstat(input_file.fileno())
        if not stat.S_ISREG(info.st_mode):
            raise Stop('Expected a regular resource file')
        fd, temporary = tempfile.mkstemp(prefix='.hmiplus-resource-', dir=os.path.dirname(destination))
        try:
            checksum = hashlib.sha256()
            size = 0
            with os.fdopen(fd, 'wb') as output:
                for block in iter(lambda: input_file.read(1024*1024), b''):
                    output.write(block)
                    checksum.update(block)
                    size += len(block)
                if size != info.st_size or (expected is not None and checksum.hexdigest() != expected):
                    raise Stop('Resource changed during transfer: '+source)
                output.flush()
                if metadata is not None:
                    preserve_resource_metadata(metadata, temporary)
                else:
                    os.chmod(temporary, 0o644)
                os.fsync(output.fileno())
            os.rename(temporary, destination)
            sync_directory(os.path.dirname(destination))
        finally:
            if os.path.exists(temporary):
                os.unlink(temporary)


def validate_resource_file(path, relative):
    """Verify container format for edited resources without interpreting supplier schemas."""
    extension = os.path.splitext(relative)[1].lower()
    with open(regular(path), 'rb') as stream:
        header = stream.read(8)
    if not header and extension not in ('.txt', '.properties'):
        raise Stop('Empty binary resource')
    signatures = {'.mcf': b'\x89MCF\r\n\x1a\n', '.car': b'\xca\xfe\x01\x00',
                  '.efl': b'\xca\xfe\x16\x00', '.ops': b'\xca\xfe\x46\x00', '.gca': b'\xca\xfe'}
    if extension in signatures and not header.startswith(signatures[extension]):
        raise Stop('Unexpected resource signature')
    if extension == '.ttf' and header[:4] not in (b'\x00\x01\x00\x00', b'OTTO', b'ttcf', b'true'):
        raise Stop('Invalid font signature')
    if extension in ('.jar', '.spla'):
        try:
            with zipfile.ZipFile(path, 'r') as archive:
                if not archive.namelist() or archive.testzip() is not None:
                    raise Stop('Invalid resource archive')
        except (IOError, OSError, RuntimeError, zipfile.BadZipfile):
            raise Stop('Invalid resource archive')


def exchange_resource_directories(first, second):
    """Linux renameat2(RENAME_EXCHANGE) makes an entire edited skin tree visible in one step."""
    import ctypes
    import platform
    if not sys.platform.startswith('linux'):
        raise Stop('Atomic Resources exchange requires Linux')
    libc = ctypes.CDLL(None, use_errno=True)
    first = first if isinstance(first, bytes) else first.encode('utf-8')
    second = second if isinstance(second, bytes) else second.encode('utf-8')
    arguments = (ctypes.c_int(-100), ctypes.c_char_p(first), ctypes.c_int(-100), ctypes.c_char_p(second), ctypes.c_uint(2))
    if hasattr(libc, 'renameat2'):
        libc.renameat2.restype = ctypes.c_int
        result = libc.renameat2(*arguments)
    else:
        # Dump: Linux 4.4.115, AArch64 Python 2.7 and glibc 2.23 (no renameat2 wrapper).
        number = {'aarch64': 276, 'x86_64': 316}.get(platform.machine())
        if number is None or ctypes.sizeof(ctypes.c_void_p) != 8:
            raise Stop('Unsupported architecture for atomic Resources exchange')
        libc.syscall.restype = ctypes.c_long
        result = libc.syscall(ctypes.c_long(number), *arguments)
    if result != 0:
        error = ctypes.get_errno()
        raise OSError(error, 'Atomic Resources exchange failed: '+os.strerror(error))


class ResourceTransfer(AssetTransfer):
    """Stream the complete Resources tree and atomically exchange validated edited files."""
    root_path = '/vw/hmi/Resources'
    folder_name = 'Resources'
    prefix = 'resources'
    actions = RESOURCE_ACTIONS

    def mount_options(self):
        options = self.device.vw_mount_options()
        if len(options.intersection(('ro', 'rw'))) != 1:
            raise Stop('Unknown Resources partition access mode')
        for row in text(self.device.p('/proc/mounts')).splitlines():
            fields = row.split()
            if len(fields) >= 2 and (fields[1] == ResourceTransfer.root_path or fields[1].startswith(ResourceTransfer.root_path+'/')):
                raise Stop('Unexpected mount over skin resources')
        return options

    def inventory(self):
        if not os.path.isdir(self.root) or os.path.islink(self.root):
            raise Stop('Resources directory unavailable')
        directories, files = [], []
        for folder, children, names in os.walk(self.root):
            if any(os.path.islink(os.path.join(folder, child)) for child in children):
                raise Stop('Unexpected linked Resources directory')
            relative = os.path.relpath(folder, self.root).replace(os.sep, '/')
            if relative != '.':
                directories.append(relative)
            for name in names:
                path = regular(os.path.join(folder, name))
                files.append(os.path.relpath(path, self.root).replace(os.sep, '/'))
        if not files:
            raise Stop('No skin resources found')
        return sorted(directories), sorted(files)

    def export(self, folder, inventory):
        directories, files = inventory
        self.asset_directory(folder, '', create=True)
        for relative in directories:
            self.asset_directory(folder, relative, create=True)
        self.progress(0, len(files))
        for done, relative in enumerate(files, 1):
            copy_resource_file(self.asset_path(self.root, relative), self.asset_path(folder, relative, create=True))
            self.progress(done, len(files))

    def collect_changes(self, folder, files):
        changes = {}
        needed = 0
        self.progress(0, len(files))
        for done, relative in enumerate(files, 1):
            try:
                source = regular(self.asset_path(folder, relative))
                target = regular(self.asset_path(self.root, relative))
                size = os.path.getsize(source)
                fingerprint = digest(source)
                if size != os.path.getsize(target) or fingerprint != digest(target):
                    validate_resource_file(source, relative)
                    changes[relative] = (source, fingerprint)
                    needed += size
            except (Stop, IOError, OSError) as error:
                raise AssetTransferError('invalid', relative+': '+str(error))
            self.progress(done, len(files))
        return changes, needed

    def import_files(self, folder, inventory):
        changes, needed = self.collect_changes(folder, inventory[1])
        self.replace_tree(inventory, changes, needed)

    def replace_tree(self, inventory, changes, needed, image_rebuild=None):
        directories, files = inventory
        if not changes and image_rebuild is None:
            return

        parent = os.path.dirname(self.root)
        if hasattr(os, 'statvfs'):
            info = os.statvfs(parent)
            available = info.f_bavail * info.f_frsize
        else:
            available = shutil.disk_usage(parent).free
        if needed > available:
            raise AssetTransferError('space')

        was_readonly = 'ro' in self.mount_options()
        stage = None
        exchanged = False
        durable = False
        try:
            if was_readonly:
                self.device.ensure_vw_writable()
            # Only edited files need duplicate storage; unchanged files are hard linked into
            # the sibling tree. No active Resources path is changed before the final exchange.
            stage = tempfile.mkdtemp(prefix='.hmiplus-resources-', dir=parent)
            for relative in directories:
                mkdir(os.path.join(stage, relative))
            self.progress(0, len(files))
            for done, relative in enumerate(files, 1):
                destination = self.asset_path(stage, relative)
                target = self.asset_path(self.root, relative)
                if relative in changes:
                    source, fingerprint = changes[relative]
                    copy_resource_file(source, destination, fingerprint, metadata=target)
                    validate_resource_file(destination, relative)
                elif relative == 'images.mcf' and image_rebuild is not None:
                    image_rebuild(destination)
                    preserve_resource_metadata(target, destination)
                    with open(destination, 'rb') as stream:
                        os.fsync(stream.fileno())
                else:
                    os.link(target, destination)
                self.progress(done, len(files))
            for relative in reversed([''] + directories):
                source = self.asset_directory(self.root, relative)
                destination = self.asset_directory(stage, relative)
                preserve_resource_metadata(source, destination)
                sync_directory(destination)
            exchange_resource_directories(self.root, stage)
            exchanged = True
            sync_directory(parent)
            durable = True
        finally:
            if stage is not None and (not exchanged or durable):
                try:
                    shutil.rmtree(stage)
                    sync_directory(parent)
                except OSError as error:
                    print('HMI+: retained Resources staging tree '+stage+': '+str(error), file=sys.stderr)
            elif stage is not None:
                print('HMI+: retained original Resources tree '+stage+' after directory sync failure', file=sys.stderr)
            if was_readonly and 'rw' in self.mount_options():
                self.device.runner(['mount', '-o', 'remount,ro', '/dev/mmcblk0p55', '/vw'], timeout=20)
                if 'ro' not in self.mount_options():
                    raise Stop('Resources partition did not return to read-only')


def discover_image_skins(device):
    root = device.p(ResourceTransfer.root_path)
    if not os.path.isdir(root) or os.path.islink(root):
        return []
    skins = []
    for name in os.listdir(root):
        path = os.path.join(root, name)
        archive = os.path.join(path, 'images.mcf')
        if (re.match(r'^skin[0-9]{1,3}$', name) and os.path.isdir(path) and not os.path.islink(path) and
                os.path.isfile(archive) and not os.path.islink(archive)):
            skins.append(name)
    return sorted(skins, key=lambda skin: (int(skin[4:]), skin))


def report_skin_images(device, request_id='', action='', result='ready', done=None, total=None):
    path = device.p('/run/hmiplus/skin-images.properties')
    skins = ','.join(discover_image_skins(device))
    value = 'request_id=%s\naction=%s\nresult=%s\nskins=%s\n' % (request_id, action, result, skins)
    if done is not None and total is not None:
        value += 'done=%d\ntotal=%d\n' % (done, total)
    if result == 'working':
        value += 'worker_pid=%d\n' % os.getpid()
    atomic(path, value)
    device.label(path)


def load_skin_image_codec():
    # Execute only the packaged helper source, never an externally added bytecode cache.
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'skin_images.py')
    module = types.ModuleType('hmiplus_skin_images')
    module.__file__ = path
    eval(compile(read(regular(path)), path, 'exec'), module.__dict__)
    return module


class SkinImageTransfer(ResourceTransfer):
    """Export one selected skin with editable bitmaps; rebuild its MCF on import."""
    prefix = 'skin-images'

    def __init__(self, device, skin):
        if skin not in discover_image_skins(device):
            raise AssetTransferError('unavailable')
        self.skin = skin
        self.root_path = ResourceTransfer.root_path + '/' + skin
        self.actions = ('skin-images-export-'+skin, 'skin-images-import-'+skin)
        AssetTransfer.__init__(self, device)

    def report(self, request_id='', action='', result='ready', done=None, total=None):
        report_skin_images(self.device, request_id, action, result, done, total)

    def inventory(self):
        directories, files = ResourceTransfer.inventory(self)
        if 'images.mcf' not in files or 'images' in directories or 'images' in files:
            raise Stop('Unexpected selected skin layout')
        return directories, files

    def map_hash(self):
        return digest(regular(os.path.join(self.root, 'imageidmap.mcf')))

    def export(self, folder, inventory):
        codec = load_skin_image_codec()
        selected = self.asset_directory(folder, self.skin, create=True)
        images = self.asset_directory(selected, 'images', create=True)
        manifest_path = self.asset_path(images, 'manifest.json')
        if os.path.lexists(manifest_path):
            os.unlink(regular(manifest_path))
            sync_directory(images)
        directories, files = inventory
        ResourceTransfer.export(self, selected, (directories, [path for path in files if path != 'images.mcf']))
        lookup = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'skin_image_names.json.gz')
        image_map = os.path.join(self.root, 'imageidmap.mcf')
        names = codec.load_names(lookup, self.skin, image_map, os.path.join(self.root, 'viewhandler.jar'))
        try:
            manifest = codec.export_images(os.path.join(self.root, 'images.mcf'), self.skin, self.map_hash(),
                                           names, lambda path: self.asset_path(images, path, create=True),
                                           progress=self.progress)
        except codec.ImageError as error:
            raise AssetTransferError('invalid', str(error))
        # A complete manifest is published only after every PNG is exported.
        atomic(manifest_path, json.dumps(manifest, indent=2, sort_keys=True)+'\n')

    def import_files(self, folder, inventory):
        codec = load_skin_image_codec()
        selected = self.asset_directory(folder, self.skin)
        images = self.asset_directory(selected, 'images')
        archive = os.path.join(self.root, 'images.mcf')
        changes, needed = self.collect_changes(selected, [path for path in inventory[1] if path != 'images.mcf'])
        try:
            archive_hash, image_changes = codec.plan_import(archive, self.skin, self.map_hash(),
                                                            self.asset_path(images, 'manifest.json'),
                                                            lambda path: self.asset_path(images, path),
                                                            exported_map_hash=digest(regular(self.asset_path(selected, 'imageidmap.mcf'))),
                                                            progress=self.progress)
        except (codec.ImageError, ValueError, KeyError, TypeError, IOError, OSError) as error:
            raise AssetTransferError('invalid', str(error))
        rebuild = None
        if image_changes:
            needed += os.path.getsize(archive)
            def rebuild(destination):
                try:
                    codec.rebuild_images(archive, destination, archive_hash, image_changes,
                                         progress=self.progress)
                except codec.ImageError as error:
                    raise AssetTransferError('invalid', str(error))
        self.replace_tree(inventory, changes, needed, image_rebuild=rebuild)


def worker(device):
    import fcntl
    lock = open(device.p('/run/hmiplus/worker.lock'), 'a')
    try:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except IOError:
        return
    gate = device.p('/run/hmiplus/boot-health.gate')
    selection = device.p('/run/hmiplus/release')
    if (os.path.isfile(gate) and os.path.isfile(selection) and
            text(regular(gate)).strip() == 'oem '+text(regular(selection)).strip()):
        print('HMI+: USB recovery marker active; background worker skipped')
        lock.close()
        return
    requests = device.p('/run/hmiplus/requests')
    mkdir(requests)
    device.label(requests)
    os.chmod(requests, 0o733)
    current = device.current()
    if current:
        release = load(os.path.join(current, 'installed.json'))['release']
        device.emit('idle', 'HMI+ ready. Insert USB and check for updates.', message_id='idle', installed=release)
    developer = 'pending'
    deadline = time.time()+90
    while time.time() < deadline:
        try:
            # Type=notify becomes active after the factory HMI reports ready.
            # Apply after its adaptation setters, so startup cannot reset the flag.
            if device.runner(['systemctl', 'is-active', 'vw-hmi.service'], timeout=3).strip() == 'active':
                developer = device.developer()
                if developer == 'enabled':
                    break
        except Stop:
            pass
        time.sleep(3)
    device.emit('idle', 'HMI+ ready; Developer Menu '+developer+'.', message_id='developer', developer=developer)
    device.ssh_status('ready')
    sounds = LifecycleSounds(device)
    try:
        sounds.prepare_boot(stock=not current or not os.path.isfile(selection) or text(regular(selection)).strip() != current)
        sounds.report()
    except Exception as error:
        print('HMI+: lifecycle sound worker unavailable: '+str(error), file=sys.stderr)
    asset_transfers = (Startscreens(device), ResourceTransfer(device))
    asset_actions = {action: transfer for transfer in asset_transfers for action in transfer.actions}
    for transfer in asset_transfers:
        try:
            transfer.report()
        except Exception as error:
            print('HMI+: asset transfer worker unavailable: '+str(error), file=sys.stderr)
    try:
        report_skin_images(device)
    except Exception as error:
        print('HMI+: skin image transfer worker unavailable: '+str(error), file=sys.stderr)
    while True:
        for path in sorted(glob.glob(os.path.join(requests, '*.request'))):
            try:
                if os.path.getsize(regular(path)) > 200:
                    raise Stop('Invalid HMI+ request')
                value = text(path).strip().split('\n')
                os.unlink(path)
                allowed = ACTIONS + (SSH_ACTION,) + SOUND_ACTIONS + ASSET_TRANSFER_ACTIONS
                skin_action = SKIN_IMAGE_ACTION.match(value[0]) if len(value) == 2 else None
                if len(value) != 2 or (value[0] not in allowed and not skin_action) or not re.match(r'^[a-f0-9-]{8,64}$', value[1]):
                    raise Stop('Invalid HMI+ request')
                if value[0] in SOUND_ACTIONS:
                    sounds.request(value[0], value[1])
                    continue
                if value[0] in asset_actions:
                    asset_actions[value[0]].request(value[0], value[1])
                    continue
                if skin_action:
                    try:
                        SkinImageTransfer(device, skin_action.group(2)).request(value[0], value[1])
                    except AssetTransferError as error:
                        report_skin_images(device, value[1], value[0], error.code)
                    continue
                handle_request(device, value[0], value[1])
            except Exception as error:
                device.emit('error', str(error))
        time.sleep(1)


def main():
    device = Device()
    if os.geteuid() != 0:
        raise Stop('HMI+ installation requires an authorized root context')
    if len(sys.argv) == 2 and sys.argv[1] == 'boot-select':
        device.boot_select()
    elif len(sys.argv) == 3 and sys.argv[1] == 'boot-usb-recovery':
        try:
            carplay_preflight = os.environ.get('HMIPLUS_CARPLAY_PREFLIGHT') == '1'
            return 0 if device.boot_usb_recovery(sys.argv[2], carplay_preflight) else 1
        except Exception as error:
            print('HMI+: USB recovery check failed: ' + str(error), file=sys.stderr)
            return 2
    elif len(sys.argv) == 2 and sys.argv[1] == 'boot-prepare':
        try:
            device.ensure_vw_writable()
        except Exception as error:
            print('HMI+: boot preparation failed: ' + str(error), file=sys.stderr)
            return 1
    elif len(sys.argv) == 2 and sys.argv[1] == 'worker':
        worker(device)
    else:
        action = sys.argv[1] if len(sys.argv) > 1 else 'install'
        supplied = sys.argv[2] if len(sys.argv) == 3 else None
        try:
            device.run(action, supplied)
        except Exception as error:
            device.emit('error', str(error))
            return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())

"""MU1940 SmartLink fixes based on lonsdaleite/lg-moi3-fixes v1.3.0."""
import hashlib
import struct
from pathlib import Path

STOCK = {
    'simplenav': '925fe647edd907f6efda22a3920f46857e2cdfc114386ec9afc76b6074742db6',
    'carplay': '796a7f7e4461010c2ff347838686af11c78132d24707d92515d321e1c9e5e37c',
}
STOCK_UNIT = {
    'simplenav': '79522413e01fa7bf7507d4fe970193a43e39fdd39547929ecb73ac686e9f7b5c',
    'carplay': '74f1fbab6470f462d937a37cd31a55277a0aa13e9aa2c211f9fb138afde09b3f',
}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def replace_at(image, offset, expected, replacement):
    if len(expected) != len(replacement) or image[offset:offset + len(expected)] != expected:
        raise ValueError(f'Unexpected factory bytes at {offset:#x}')
    image[offset:offset + len(expected)] = replacement


def patch(name, stock):
    if sha(stock) != STOCK[name]:
        raise ValueError(f'Unrecognized stock MU1940 {name}')
    image = bytearray(stock)
    if name == 'simplenav':
        # Load the route count and skip directly to the existing unlock/cleanup
        # when it is zero. Replace the trace call ahead of the first list access.
        site, cleanup = 0x2075C, 0x20778
        load_count = 0xF94196A0
        branch_if_empty = 0xB4000000 | (((cleanup - (site + 4)) // 4) << 5)
        replace_at(image, site, struct.pack('<II', 0x91312320, 0x97FFCAC4),
                   struct.pack('<II', load_count, branch_if_empty))
    else:
        # GNSS and dead reckoning use separate double-precision GGA divisors.
        for offset in (0x271288, 0x2714C8):
            replace_at(image, offset, struct.pack('<d', 100.0), struct.pack('<d', 1000.0))
    return bytes(image)


def payload(dump):
    files = {}
    profile = []
    for name in STOCK:
        path = dump / 'lge/app_rw/smartlink' / name / name
        if not path.is_file():
            path = dump / 'smartlink' / name / name
        unit = dump / 'lib/systemd/system' / (name + '.service')
        if sha(unit.read_bytes()) != STOCK_UNIT[name]:
            raise ValueError(f'Unexpected factory {name} service')
        files[name] = patch(name, path.read_bytes())
        profile.append(f'{name} {STOCK[name]} {sha(files[name])} {STOCK_UNIT[name]}\n')
    files['profile'] = ''.join(profile).encode('ascii')
    files['boot.sh'] = Path(__file__).with_name('mu1940_smartlink_boot.sh').read_bytes().replace(b'\r\n', b'\n')
    return files

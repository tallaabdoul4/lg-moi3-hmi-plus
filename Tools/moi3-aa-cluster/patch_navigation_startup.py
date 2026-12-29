#!/usr/bin/env python3
"""Repair Simplenav initialization on the exact MOI3 executable's warm start.

Only the existing-marker startup call is redirected. The cold-start path and
readiness marker remain intact. Output is a separate file; never patch in place.
"""
import argparse
import hashlib
import json
import struct
from pathlib import Path

STOCK_SHA = 'c39c81dc48c70d064e1597c09a4646e12847863716fc37e4dbfc0bbc034a8bec'
STOCK_1940_SHA = 'aba35a6c55ebb901af4d84993a2ae9bec722fe706ff28ea883dddc156749b78a'
EXECUTABLE_SEGMENT_ENDS = {STOCK_SHA: 0x12230E, STOCK_1940_SHA: 0x12206A}
SITE = 0x54084
CAVE = 0x122310
SINGLETON = 0x137E28
ALIVE = 0x89DD8
NEW = 0x52B60
CTOR = 0x89258
INIT = 0x89340


def branch(pc, target, link=True):
    delta = target - pc
    assert delta % 4 == 0 and -(1 << 27) <= delta < (1 << 27)
    return (0x94000000 if link else 0x14000000) | ((delta // 4) & 0x3FFFFFF)


def payload():
    words = []

    def emit(word):
        words.append(word)

    def call(target):
        emit(branch(CAVE + len(words) * 4, target))

    emit(0xA9BE7BFD)  # stp x29,x30,[sp,#-32]!
    emit(0xA90153F3)  # stp x19,x20,[sp,#16]
    emit(0x910003FD)  # mov x29,sp
    call(ALIVE)       # preserve the replaced call and its original argument
    pc = CAVE + len(words) * 4
    pages = ((SINGLETON & ~4095) - (pc & ~4095)) // 4096
    emit(0x90000013 | ((pages & 3) << 29) | (((pages >> 2) & 0x7FFFF) << 5))
    emit(0x91000273 | ((SINGLETON & 4095) << 10))  # add x19,x19,#lo12
    emit(0xF9400260)  # ldr x0,[x19]
    skip = len(words)
    emit(0)           # cbnz x0,init
    emit(0xD2800000 | (0x10C8 << 5))  # mov x0,#sizeof(CSimplenav)
    call(NEW)
    emit(0xAA0003F4)  # mov x20,x0
    call(CTOR)
    emit(0xF9000274)  # str x20,[x19]
    emit(0xAA1403E0)  # mov x0,x20
    words[skip] = 0xB5000000 | ((len(words) - skip) << 5)
    call(INIT)
    emit(0xA94153F3)  # ldp x19,x20,[sp,#16]
    emit(0xA8C27BFD)  # ldp x29,x30,[sp],#32
    emit(0xD65F03C0)  # ret
    return struct.pack('<' + 'I' * len(words), *words)


def patch(data):
    stock_end = EXECUTABLE_SEGMENT_ENDS.get(hashlib.sha256(data).hexdigest())
    if stock_end is None:
        raise ValueError('Unsupported executable: exact stock SHA256 required')
    blob = payload()
    if data[SITE:SITE+4] != struct.pack('<I', branch(SITE, ALIVE)) or any(data[CAVE:0x122668]):
        raise ValueError('Unexpected startup call or executable segment padding')
    result = bytearray(data)
    phoff = struct.unpack_from('<Q', data, 32)[0]
    phsize, phcount = struct.unpack_from('<HH', data, 54)
    found = False
    for n in range(phcount):
        off = phoff + n * phsize
        kind, flags, fileoff, va, pa, filesz, memsz, align = struct.unpack_from('<II6Q', data, off)
        if kind == 1 and flags == 5 and fileoff == va == 0:
            if filesz != stock_end or memsz != stock_end:
                raise ValueError('Unexpected executable segment size')
            struct.pack_into('<QQ', result, off + 32, CAVE + len(blob), CAVE + len(blob))
            found = True
    if not found:
        raise ValueError('Missing executable segment')
    result[SITE:SITE+4] = struct.pack('<I', branch(SITE, CAVE))
    result[CAVE:CAVE+len(blob)] = blob
    assert len(result) == len(data)
    return bytes(result)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('stock', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    if args.stock.resolve() == args.output.resolve() or args.output.exists():
        parser.error('Output must be a new separate file')
    stock = args.stock.read_bytes()
    output = patch(stock)
    args.output.write_bytes(output)
    print(json.dumps({'stock_sha256': hashlib.sha256(stock).hexdigest(), 'patched_sha256': hashlib.sha256(output).hexdigest(),
                      'site': hex(SITE), 'payload_address': hex(CAVE), 'payload_bytes': len(payload())}))


if __name__ == '__main__':
    main()

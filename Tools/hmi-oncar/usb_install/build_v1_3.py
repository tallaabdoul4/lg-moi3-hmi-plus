#!/usr/bin/env python3
"""Build the exact HMI+ v1.3 Final USB ZIP from pinned public inputs."""

import argparse
import hashlib
import json
from pathlib import Path
import shutil
from zipfile import ZipFile

from finalize_mu1940 import OUTPUT_NAME, finalize
from prepare_mu1940 import build


CANDIDATE_NAME = 'HMIPlus-1.3-MOI3-1940-1988-1989-smartlink-reconnect-offline-candidate.zip'
CANDIDATE_SHA = '0ce9d83b4c8852fa57a1164ec388e3ec11b72a710c756c65eea5c39e0c218146'
FINAL_SHA = 'e5e7c03af375c0acf0acd0deee8b578b87c6b13709335bee0cdf65c5a1370c91'
PUBLIC_NAME = 'HMIPlus-v1.3-Final-MOI3-1940-1988-1989.zip'
MANIFEST = Path(__file__).with_name('v1.3-release-manifest.json')


def sha(path):
    result = hashlib.sha256()
    with path.open('rb') as source:
        for block in iter(lambda: source.read(1024 * 1024), b''):
            result.update(block)
    return result.hexdigest()


def matching(path, expected):
    return path.is_file() and sha(path) == expected


def verify_members(path):
    expected = json.loads(MANIFEST.read_text(encoding='utf-8'))['members']
    with ZipFile(path) as archive:
        if archive.testzip() is not None or set(archive.namelist()) != set(expected):
            raise ValueError('Final ZIP inventory or CRC differs: ' + str(path))
        for name, digest in expected.items():
            if hashlib.sha256(archive.read(name)).hexdigest() != digest:
                raise ValueError('Final ZIP member differs: ' + name)


def run(args):
    out = args.out.resolve()
    candidate_dir = out / 'candidate'
    final_dir = out / 'final'
    candidate = candidate_dir / CANDIDATE_NAME
    final = final_dir / OUTPUT_NAME
    public = out / PUBLIC_NAME

    if not matching(candidate, CANDIDATE_SHA):
        if candidate.exists():
            raise ValueError('Existing candidate differs: ' + str(candidate))
        build(args.dump, args.reference_dump, args.base, candidate_dir, args.reconnect_guard)
    if not matching(candidate, CANDIDATE_SHA):
        raise ValueError('Candidate SHA-256 differs: ' + str(candidate))

    if not final.exists():
        finalize(candidate, final_dir)
    verify_members(final)

    if public.exists():
        verify_members(public)
    if not public.exists():
        shutil.copyfile(final, public)
    verify_members(public)
    actual = sha(public)
    (out / (PUBLIC_NAME + '.sha256')).write_text(
        actual + '  ' + PUBLIC_NAME + '\n', encoding='ascii')
    print('HMI+ v1.3 Final:', public)
    print('SHA-256:', actual)
    if actual != FINAL_SHA:
        print('Archive compression differs from the published ZIP; all 86 member hashes match.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--dump', type=Path, required=True, help='stock MU1940 dump root')
    parser.add_argument('--reference-dump', type=Path, required=True, help='stock MU1989 dump root')
    parser.add_argument('--base', type=Path, required=True, help='pinned USB99 full ZIP')
    parser.add_argument('--reconnect-guard', type=Path, required=True,
                        help='pinned lonsdaleite v1.3.0 src/mute_guard.py')
    parser.add_argument('--out', type=Path, default=Path('build/HMIPlus-v1.3-Final'))
    run(parser.parse_args())

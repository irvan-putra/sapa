#!/usr/bin/env python3
"""Print what a JaCoCo .exec file actually holds: classes, probes, probes hit.

The report counters alone cannot tell two very different failures apart: an
execution file whose probes were never hit, and one whose class ids match
nothing the analyzer is looking at. Both render as "0 covered". This reads the
file directly.

Format: a 0x01 magic byte and a version character, then repeated records of an
8-byte class id followed by a boolean array (varint length, then bits packed
into ceil(length / 8) bytes, least significant bit first).
"""
import sys


def read_varint(data, i):
    value = 0
    shift = 0
    while True:
        b = data[i]
        i += 1
        value |= (b & 0x7F) << shift
        if not b & 0x80:
            return value, i
        shift += 7


def main(path):
    with open(path, 'rb') as fh:
        data = fh.read()
    if not data or data[0] != 0x01:
        print('not a JaCoCo execution file')
        return 1
    i = 3
    classes = 0
    probes = 0
    hit = 0
    touched = 0
    sessions = 1
    while i < len(data):
        # Every dump appends its own header before its records, so a file that
        # two writers touched, or that was written twice, carries more than one.
        if data[i] == 0x01 and data[i:i + 3] == b'\x01\x00\x56':
            sessions += 1
            i += 3
            continue
        i += 8
        length, i = read_varint(data, i)
        packed = (length + 7) // 8
        chunk = data[i:i + packed]
        i += packed
        classes += 1
        probes += length
        hits = 0
        for n, byte in enumerate(chunk):
            bits = min(8, length - n * 8)
            hits += bin(byte & ((1 << bits) - 1)).count('1')
        hit += hits
        if hits:
            touched += 1
    print(f'sessions {sessions} classes {classes} probes {probes} hit {hit} classes-with-hits {touched}')
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1]))

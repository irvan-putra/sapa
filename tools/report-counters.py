#!/usr/bin/env python3
"""Print the four measures a JaCoCo XML report records, in one line.

Used by the coverage workflow to say what each report it produced actually contains, so a report that
measured nothing is visible in the job log instead of only in the gate's refusal.
"""

import sys
import xml.etree.ElementTree as ET

WANT = ("INSTRUCTION", "BRANCH", "LINE", "METHOD")


def main():
    root = ET.parse(sys.argv[1]).getroot()
    counts = {c.get("type"): (c.get("missed"), c.get("covered")) for c in root.findall("counter")}
    print(" ".join(f"{kind.lower()} {counts.get(kind, ('0', '0'))[1]}/{sum(int(x) for x in counts.get(kind, ('0', '0')))}" for kind in WANT))
    return 0


if __name__ == "__main__":
    sys.exit(main())

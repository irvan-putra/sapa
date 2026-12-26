#!/usr/bin/env python3
"""Merge the unit-test and device coverage reports into one JaCoCo report.

sapa's gate counts every line the repository writes, and two of the places it writes code cannot be
measured in the same run: the JVM tests reach the counting logic and the Android framework through
Robolectric, while the three ONNX Runtime calls and the key vault only run on a device. Each run
produces its own JaCoCo XML. This adds them together, file by file and line by line, so the gate
reads one report in which every line is measured where it can be measured.

Neither input is optional. A missing report is an error, never a reason to gate on half the
evidence: a green gate has to mean both runs happened.

Usage:
    python3 tools/merge-coverage.py --unit app/build/reports/jacoco/jacocoTestReport/jacocoTestReport.xml \\
        --device device-coverage/report.xml --out build/coverage-merged.xml
"""

import argparse
import os
import sys
import xml.etree.ElementTree as ET

COUNTERS = ("INSTRUCTION", "BRANCH", "LINE", "COMPLEXITY", "METHOD", "CLASS")


def add_counters(target, source):
    """Sum a <counter> set onto another, by type."""
    by_type = {c.get("type"): c for c in target.findall("counter")}
    for c in source.findall("counter"):
        kind = c.get("type")
        if kind not in by_type:
            copy = ET.SubElement(target, "counter", {"type": kind, "missed": "0", "covered": "0"})
            by_type[kind] = copy
        by_type[kind].set("missed", str(int(by_type[kind].get("missed")) + int(c.get("missed"))))
        by_type[kind].set("covered", str(int(by_type[kind].get("covered")) + int(c.get("covered"))))


def merge_line(into, source):
    """Sum the four numbers a JaCoCo <line> carries: instructions and branches, missed and covered."""
    for field in ("mi", "ci", "mb", "cb"):
        into.set(field, str(int(into.get(field, "0")) + int(source.get(field, "0"))))


def merge_files(into, source):
    """Sum one sourcefile element onto another: its lines by number, then its counters."""
    lines = {el.get("nr"): el for el in into.findall("line")}
    for el in source.findall("line"):
        nr = el.get("nr")
        if nr in lines:
            merge_line(lines[nr], el)
        else:
            into.append(ET.fromstring(ET.tostring(el)))
    add_counters(into, source)


def merge_packages(into, source):
    packages = {p.get("name"): p for p in into.findall("package")}
    for pkg in source.findall("package"):
        name = pkg.get("name")
        if name not in packages:
            packages[name] = ET.SubElement(into, "package", {"name": name})
        files = {sf.get("name"): sf for sf in packages[name].findall("sourcefile")}
        for sf in pkg.findall("sourcefile"):
            if sf.get("name") in files:
                merge_files(files[sf.get("name")], sf)
            else:
                packages[name].append(ET.fromstring(ET.tostring(sf)))
        add_counters(packages[name], pkg)


def read(path, label):
    if not os.path.exists(path):
        sys.exit(f"merge-coverage: the {label} report is missing at {path}, so there is nothing to merge")
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as exc:
        sys.exit(f"merge-coverage: the {label} report at {path} is not readable XML: {exc}")
    if root.tag != "report":
        sys.exit(f"merge-coverage: the {label} report at {path} is not a JaCoCo report")
    return root


def line_total(root):
    """Covered lines in a report, whether the counters sit on the report or only on classes."""
    direct = sum(int(c.get("covered")) for c in root.findall("counter") if c.get("type") == "LINE")
    if direct:
        return direct
    return sum(int(c.get("covered")) for cls in root.iter("class")
               for c in cls.findall("counter") if c.get("type") == "LINE")


def recount(root):
    """Write the report-level counters the history recorder reads.

    The merged report is built from source files, and JaCoCo's per-line numbers carry
    everything the recorder needs: a line counts as covered when any of its instructions was,
    and its instructions and branches are summed as they stand. The inputs do not always carry
    report-level counters either, which is why this is computed rather than copied.
    """
    totals = {"INSTRUCTION": [0, 0], "BRANCH": [0, 0], "LINE": [0, 0]}
    for line in root.iter("line"):
        mi, ci = int(line.get("mi", 0)), int(line.get("ci", 0))
        mb, cb = int(line.get("mb", 0)), int(line.get("cb", 0))
        totals["INSTRUCTION"][0] += mi
        totals["INSTRUCTION"][1] += ci
        totals["BRANCH"][0] += mb
        totals["BRANCH"][1] += cb
        if ci > 0:
            totals["LINE"][1] += 1
        elif mi > 0:
            totals["LINE"][0] += 1
    for existing in root.findall("counter"):
        root.remove(existing)
    for kind, (missed, covered) in totals.items():
        ET.SubElement(root, "counter", {"type": kind, "missed": str(missed), "covered": str(covered)})


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--unit", required=True, help="the JVM unit-test JaCoCo report")
    ap.add_argument("--device", required=True, help="the instrumented-run JaCoCo report")
    ap.add_argument("--out", required=True, help="where to write the merged report")
    args = ap.parse_args()

    unit = read(args.unit, "unit-test")
    device = read(args.device, "device")

    # An empty report is the failure mode this merge exists to catch: with coverage switched on for
    # the debug build, a plain unit-test task produced a report where every line was missed, and the
    # job stayed green because an empty report is not an error. Refuse it here instead.
    for label, root in (("unit-test", unit), ("device", device)):
        covered = line_total(root)
        if covered == 0:
            sys.exit(
                f"merge-coverage: the {label} report records no covered line at all, so that run "
                "measured nothing; refusing to gate on it"
            )

    merged = ET.Element("report", {"name": "sapa merged (unit tests + device)"})
    merge_packages(merged, unit)
    merge_packages(merged, device)
    add_counters(merged, unit)
    add_counters(merged, device)
    recount(merged)

    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    ET.ElementTree(merged).write(args.out, encoding="utf-8", xml_declaration=True)
    print(f"merged coverage written to {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

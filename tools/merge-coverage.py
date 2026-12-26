#!/usr/bin/env python3
"""Merge the unit-test and device coverage reports into one JaCoCo report.

sapa's gate counts every line the repository writes, and two of the places it writes code cannot be
measured in the same run: the JVM tests reach the counting logic and the Android framework through
Robolectric, while the three ONNX Runtime calls and the key vault only run on a device. Each run
produces its own JaCoCo XML. This merges them, file by file and line by line, so the gate reads one
report in which every line is measured where it can be measured.

Union, not addition
-------------------
Both runs instrument the same bytecode, so a line is covered when *either* run covered it: the two
reports are two measurements of one thing, not two things. Summing them instead - which this script
used to do for the per-sourcefile counters - counts a line covered by one run and missed by the other
as one covered *and* one missed, so a file that the unit tests measure completely and the device run
never touches still fails the gate. The report-level counters were rebuilt from the line elements and
so were already a union, which is why the two figures disagreed. Every counter here is now the union:
per line the covered count is the larger of the two and the missed count the smaller, and each
sourcefile's instruction, branch and line counters are rebuilt from those merged lines. Method, class
and complexity counts cannot be derived from lines, so they take the same larger-covered/smaller-missed
rule. Merging a report with itself is then a no-op, which is what `tools/merge-coverage.py` checks.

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

# The three counters a JaCoCo <line> carries enough information to rebuild.
FROM_LINES = ("INSTRUCTION", "BRANCH", "LINE")


def counter(element, kind):
    """The <counter> of one type on an element, made if it is not there yet."""
    for c in element.findall("counter"):
        if c.get("type") == kind:
            return c
    return ET.SubElement(element, "counter", {"type": kind, "missed": "0", "covered": "0"})


def set_counter(element, kind, missed, covered):
    c = counter(element, kind)
    c.set("missed", str(missed))
    c.set("covered", str(covered))


def union_counters(into, source):
    """Two measurements of the same bytecode: covered where either run covered it.

    For method, class and complexity counts, which no line carries, this is the whole rule.
    """
    for c in source.findall("counter"):
        kind = c.get("type")
        target = counter(into, kind)
        if target is into.findall("counter")[-1] and target.get("missed") == "0" and target.get("covered") == "0":
            # freshly made: take this report's numbers as the starting point
            target.set("missed", c.get("missed"))
            target.set("covered", c.get("covered"))
            continue
        target.set("missed", str(min(int(target.get("missed")), int(c.get("missed")))))
        target.set("covered", str(max(int(target.get("covered")), int(c.get("covered")))))


def merge_line(into, source):
    """One line measured by both runs: covered instructions are the larger, missed the smaller."""
    for field, other, pick in (("ci", "ci", max), ("mi", "mi", min), ("cb", "cb", max), ("mb", "mb", min)):
        into.set(field, str(pick(int(into.get(field, "0")), int(source.get(other, "0")))))


def merge_files(into, source):
    """One sourcefile measured by both runs: its lines by number, then its counters as a union."""
    lines = {el.get("nr"): el for el in into.findall("line")}
    for el in source.findall("line"):
        nr = el.get("nr")
        if nr in lines:
            merge_line(lines[nr], el)
        else:
            into.append(ET.fromstring(ET.tostring(el)))
    union_counters(into, source)


def merge_class(into, source):
    """One class measured by both runs: its methods by name and descriptor, then its own counters."""
    methods = {m.get("name") + m.get("desc"): m for m in into.findall("method")}
    for m in source.findall("method"):
        key = m.get("name") + m.get("desc")
        if key in methods:
            union_counters(methods[key], m)
        else:
            into.append(ET.fromstring(ET.tostring(m)))
    union_counters(into, source)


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
        classes = {c.get("name"): c for c in packages[name].findall("class")}
        for cls in pkg.findall("class"):
            if cls.get("name") in classes:
                merge_class(classes[cls.get("name")], cls)
            else:
                packages[name].append(ET.fromstring(ET.tostring(cls)))
        union_counters(packages[name], pkg)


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


def rebuild_from_lines(element):
    """Instruction, branch and line counters recomputed from the merged lines of one sourcefile."""
    totals = {kind: [0, 0] for kind in FROM_LINES}
    for line in element.findall("line"):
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
    for kind, (missed, covered) in totals.items():
        set_counter(element, kind, missed, covered)


def sum_children(element, children):
    """A package or report counter as the sum of the elements it holds."""
    for kind in COUNTERS:
        missed = covered = 0
        for child in children:
            for c in child.findall("counter"):
                if c.get("type") == kind:
                    missed += int(c.get("missed"))
                    covered += int(c.get("covered"))
        if missed or covered:
            set_counter(element, kind, missed, covered)


def rebuild_class(cls):
    """A class counted from its methods: a method is one function, covered when any of it ran."""
    for kind in ("INSTRUCTION", "BRANCH", "LINE", "COMPLEXITY"):
        missed = covered = 0
        for m in cls.findall("method"):
            for c in m.findall("counter"):
                if c.get("type") == kind:
                    missed += int(c.get("missed"))
                    covered += int(c.get("covered"))
        set_counter(cls, kind, missed, covered)
    ran = sum(1 for m in cls.findall("method") if int(counter(m, "INSTRUCTION").get("covered")) > 0)
    set_counter(cls, "METHOD", len(cls.findall("method")) - ran, ran)
    set_counter(cls, "CLASS", 0 if ran else 1, 1 if ran else 0)


def rebuild_functions(sf, classes):
    """A file's functions from the methods its classes hold.

    The two runs reach different methods: the unit tests replace the counter factory, the device test
    calls it. Unioning the file's function totals with a larger-covered/smaller-missed rule let one
    run's miss stand even when the other run measured that very method, so the count never cleared.
    """
    mine = [c for c in classes if c.get("sourcefilename") == sf.get("name")]
    if not mine:
        return
    missed = covered = 0
    for cls in mine:
        for m in cls.findall("method"):
            if int(counter(m, "INSTRUCTION").get("covered")) > 0:
                covered += 1
            else:
                missed += 1
    set_counter(sf, "METHOD", missed, covered)
    classes_ran = sum(1 for c in mine if int(counter(c, "INSTRUCTION").get("covered")) > 0)
    set_counter(sf, "CLASS", len(mine) - classes_ran, classes_ran)


def recount(root):
    """Rebuild every counter bottom-up: each file from its lines, each package from its files.

    The merged report is built from source files, and JaCoCo's per-line numbers carry everything the
    recorder and the gate need: a line counts as covered when any of its instructions was, and its
    instructions and branches are the union of what the two runs saw.
    """
    for pkg in root.findall("package"):
        for cls in pkg.findall("class"):
            rebuild_class(cls)
        for sf in pkg.findall("sourcefile"):
            rebuild_from_lines(sf)
            rebuild_functions(sf, pkg.findall("class"))
        sum_children(pkg, pkg.findall("sourcefile"))
    for existing in root.findall("counter"):
        root.remove(existing)
    sum_children(root, root.findall("package"))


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
    recount(merged)

    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    ET.ElementTree(merged).write(args.out, encoding="utf-8", xml_declaration=True)
    print(f"merged coverage written to {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

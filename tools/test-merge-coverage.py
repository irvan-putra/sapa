#!/usr/bin/env python3
"""Checks on tools/merge-coverage.py, run where the gate runs.

The case that matters is the one that shipped broken: a line the unit tests cover and the device run
never reaches. The two reports are two measurements of the same bytecode, so that line is covered -
once. Summing the reports instead counted it as one covered line and one missed line, which is how the
gate came to read 470 of 1212 lines when the union was 470 of 606, and how a fully tested file could
never reach 100.

    python3 tools/test-merge-coverage.py
"""

import os
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
MERGE = os.path.join(HERE, "merge-coverage.py")

LINE = '<line nr="{nr}" mi="{mi}" ci="{ci}" mb="{mb}" cb="{cb}"/>'
COUNTER = '<counter type="{type}" missed="{missed}" covered="{covered}"/>'


def sourcefile(name, lines):
    """A sourcefile element with its counters summed from its lines, as JaCoCo writes them."""
    body = "".join(LINE.format(**l) for l in lines)
    missed = sum(l["mi"] for l in lines)
    covered = sum(l["ci"] for l in lines)
    line_missed = sum(1 for l in lines if l["ci"] == 0 and l["mi"] > 0)
    line_covered = sum(1 for l in lines if l["ci"] > 0)
    branch_missed = sum(l["mb"] for l in lines)
    branch_covered = sum(l["cb"] for l in lines)
    counters = (
        COUNTER.format(type="INSTRUCTION", missed=missed, covered=covered)
        + COUNTER.format(type="BRANCH", missed=branch_missed, covered=branch_covered)
        + COUNTER.format(type="LINE", missed=line_missed, covered=line_covered)
    )
    return f'<sourcefile name="{name}">{body}{counters}</sourcefile>'


def klass(name, sourcefile_name, methods):
    """A class element with its methods, as JaCoCo writes them: a method is one function."""
    body = ""
    for method, covered in methods:
        body += (f'<method name="{method}" desc="()V" line="1">'
                 + COUNTER.format(type="INSTRUCTION", missed=0 if covered else 4, covered=4 if covered else 0)
                 + COUNTER.format(type="METHOD", missed=0 if covered else 1, covered=1 if covered else 0)
                 + "</method>")
    ran = sum(1 for _, covered in methods if covered)
    counters = (COUNTER.format(type="INSTRUCTION", missed=4 * (len(methods) - ran), covered=4 * ran)
                + COUNTER.format(type="METHOD", missed=len(methods) - ran, covered=ran)
                + COUNTER.format(type="CLASS", missed=0 if ran else 1, covered=1 if ran else 0))
    return (f'<class name="com/example/{name}" sourcefilename="{sourcefile_name}">'
            + body + counters + "</class>")


def report(files, classes=None):
    """A report shaped like JaCoCo's: packages of sourcefiles, and the totals summed on the report."""
    packages = ""
    totals = {"INSTRUCTION": [0, 0], "BRANCH": [0, 0], "LINE": [0, 0]}
    classes = classes or {}
    for pkg, sourcefiles in files.items():
        packages += (f'<package name="{pkg}">' + "".join(sourcefiles)
                     + "".join(classes.get(pkg, [])) + "</package>")
        for sf in sourcefiles:
            for c in ET.fromstring(sf).findall("counter"):
                if c.get("type") in totals:
                    totals[c.get("type")][0] += int(c.get("missed"))
                    totals[c.get("type")][1] += int(c.get("covered"))
    counters = "".join(COUNTER.format(type=kind, missed=missed, covered=covered)
                       for kind, (missed, covered) in totals.items())
    return f'<report name="synthetic">{packages}{counters}</report>'


def line(nr, mi, ci, mb=0, cb=0):
    return dict(nr=nr, mi=mi, ci=ci, mb=mb, cb=cb)


class MergeCoverage(unittest.TestCase):

    def merge(self, unit_xml, device_xml):
        with tempfile.TemporaryDirectory() as tmp:
            unit = os.path.join(tmp, "unit.xml")
            device = os.path.join(tmp, "device.xml")
            out = os.path.join(tmp, "merged.xml")
            for path, body in ((unit, unit_xml), (device, device_xml)):
                with open(path, "w", encoding="utf-8") as f:
                    f.write(body)
            result = subprocess.run([sys.executable, MERGE, "--unit", unit, "--device", device, "--out", out],
                                    capture_output=True, text=True)
            self.assertEqual(0, result.returncode, result.stderr)
            return ET.parse(out).getroot()

    def counters(self, element):
        return {c.get("type"): (int(c.get("missed")), int(c.get("covered")))
                for c in element.findall("counter")}

    def test_a_line_only_one_run_covered_is_covered_once(self):
        """The double count: unit covers line 2, device never reaches it. That is one covered line."""
        unit = report({"com/example": [sourcefile("Foo.java", [line(1, 0, 3), line(2, 0, 5), line(3, 4, 0)])]})
        device = report({"com/example": [sourcefile("Foo.java", [line(1, 0, 3), line(2, 5, 0), line(3, 4, 0)])]})
        merged = self.merge(unit, device)
        sf = merged.find(".//sourcefile")
        self.assertEqual((1, 2), self.counters(sf)["LINE"],
                         "two lines are covered in the union, and one is not")
        self.assertEqual(5, int(merged.find('.//line[@nr="2"]').get("ci")),
                         "line 2 keeps the run that did cover it, once")
        self.assertEqual(0, int(merged.find('.//line[@nr="2"]').get("mi")),
                         "and is not also recorded as missed")

    def test_branches_and_instructions_take_the_union_too(self):
        unit = report({"com/example": [sourcefile("Foo.java", [line(1, 2, 3, mb=1, cb=1)])]})
        device = report({"com/example": [sourcefile("Foo.java", [line(1, 0, 5, mb=0, cb=2)])]})
        counters = self.counters(self.merge(unit, device).find(".//sourcefile"))
        self.assertEqual((0, 5), counters["INSTRUCTION"], "instructions: the larger covered count, no double count")
        self.assertEqual((0, 2), counters["BRANCH"], "branches: the larger covered count")

    def test_merging_a_report_with_itself_changes_nothing(self):
        one = report({"com/example": [sourcefile("Foo.java", [line(1, 0, 3), line(2, 4, 0, mb=2, cb=0)])]})
        merged = self.merge(one, one)
        self.assertEqual(self.counters(ET.fromstring(one).find(".//sourcefile")),
                         self.counters(merged.find(".//sourcefile")))
        self.assertEqual(self.counters(ET.fromstring(one)), self.counters(merged))

    def test_a_file_only_one_run_measured_keeps_its_lines(self):
        unit = report({"com/example": [sourcefile("Foo.java", [line(1, 0, 3)])]})
        device = report({"com/example": [sourcefile("Foo.java", [line(1, 0, 3)]),
                                         sourcefile("Bar.java", [line(1, 0, 2), line(2, 3, 0)])]})
        files = {sf.get("name"): self.counters(sf) for sf in self.merge(unit, device).findall(".//sourcefile")}
        self.assertEqual((1, 1), files["Bar.java"]["LINE"], "the file only the device run measured is kept as it was")

    def test_a_function_each_run_missed_the_other_ran_is_covered(self):
        """The counter factory: unit tests override it, the device test calls it. One function, covered."""
        lines = [line(1, 0, 3)]
        unit = report({"com/example": [sourcefile("Foo.java", lines)]},
                      classes={"com/example": [klass("Foo", "Foo.java", [("onlyUnit", True), ("onlyDevice", False)])]})
        device = report({"com/example": [sourcefile("Foo.java", lines)]},
                        classes={"com/example": [klass("Foo", "Foo.java", [("onlyUnit", False), ("onlyDevice", True)])]})
        sf = self.merge(unit, device).find(".//sourcefile")
        self.assertEqual((0, 2), self.counters(sf)["METHOD"],
                         "each function is covered once, by the run that ran it")

    def test_a_function_neither_run_ran_is_still_missed(self):
        lines = [line(1, 0, 3)]
        one = report({"com/example": [sourcefile("Foo.java", lines)]},
                     classes={"com/example": [klass("Foo", "Foo.java", [("ran", True), ("never", False)])]})
        sf = self.merge(one, one).find(".//sourcefile")
        self.assertEqual((1, 1), self.counters(sf)["METHOD"], "a method no run reached stays missed")

    def test_a_report_with_nothing_covered_is_refused(self):
        empty = report({"com/example": [sourcefile("Foo.java", [line(1, 4, 0)])]})
        covered = report({"com/example": [sourcefile("Foo.java", [line(1, 0, 4)])]})
        with tempfile.TemporaryDirectory() as tmp:
            for name, body in (("unit.xml", empty), ("device.xml", covered)):
                with open(os.path.join(tmp, name), "w", encoding="utf-8") as f:
                    f.write(body)
            result = subprocess.run([sys.executable, MERGE, "--unit", os.path.join(tmp, "unit.xml"),
                                     "--device", os.path.join(tmp, "device.xml"),
                                     "--out", os.path.join(tmp, "out.xml")], capture_output=True, text=True)
        self.assertNotEqual(0, result.returncode, "an empty report is a failure, not half the evidence")
        self.assertIn("no covered line", result.stderr)


if __name__ == "__main__":
    unittest.main(verbosity=2)

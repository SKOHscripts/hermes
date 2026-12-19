"""Tests of the conformance checks (docs/spec/conformance.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import copy
import json
import pathlib
import shutil
import tempfile
import unittest

import conformance

REPO = pathlib.Path(__file__).resolve().parents[1]

CASE = {"id": "two-plus-two", "features": ["DEM-01"], "today": "2026-03-18", "description": "Adds two numbers.",
        "input": {"a": 2, "b": 2}, "expected": {"sum": 4}}
FIXTURE = {"format": 1, "domain": "demo", "function": "addNumbers", "reference": "app/demo.py::add",
           "kind": "function", "cases": [CASE]}


class ConformanceTest(unittest.TestCase):
    def setUp(self):
        self.root = pathlib.Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)
        (self.root / "docs/inventory").mkdir(parents=True)
        (self.root / "docs/inventory/demo.md").write_text(
            "# Demo (DEM)\n\n| ID | Feature |\n|---|---|\n| DEM-01 | Adds | \n| DEM-02 | Shows |\n| DEM-03 | Saves |\n"
            "| DEM-04 | Lists on a page |\n| DEM-05 | Reads an old file |\n")
        (self.root / "conformance/fixtures").mkdir(parents=True)
        shutil.copy(REPO / conformance.SCHEMA, self.root / conformance.SCHEMA)
        (self.root / "conformance/fixtures/README.md").write_text("Not a fixture.\n")

    def write(self, data, rel="demo/addNumbers.json", text=None):
        path = self.root / conformance.FIXTURES / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(conformance.canonical(data) if text is None else text, encoding="utf-8")

    def errors(self):
        return conformance.check(self.root)[0]

    def fixture(self, **changes):
        data = copy.deepcopy(FIXTURE)
        data.update(changes)
        return data

    def test_valid_tree_passes(self):
        """conformance R1: a fixture file that follows the schema passes; README files are not fixtures."""
        self.write(self.fixture())
        self.assertEqual(conformance.check(self.root), ([], 1, 1))

    def test_empty_tree_passes(self):
        """conformance R4: with no fixture file, the check passes with 0 files and 0 cases."""
        self.assertEqual(conformance.check(self.root), ([], 0, 0))

    def test_schema_violation_reported(self):
        """conformance R1: a case without its expected output fails, naming the missing field."""
        data = self.fixture()
        del data["cases"][0]["expected"]
        self.write(data)
        self.assertEqual(self.errors(), ["conformance/fixtures/demo/addNumbers.json: /cases/0: missing expected"])

    def test_unsupported_schema_keyword_fails(self):
        """conformance R5: a schema keyword outside the enforced subset fails the check."""
        schema = json.loads((self.root / conformance.SCHEMA).read_text())
        schema["$defs"]["id"]["maxLength"] = 40
        (self.root / conformance.SCHEMA).write_text(json.dumps(schema))
        self.assertEqual(self.errors(),
                         [f"{conformance.SCHEMA}: unsupported schema keyword maxLength at #/$defs/id"])

    def test_non_canonical_file_fails(self):
        """conformance R3: a file whose bytes differ from the canonical serialisation fails."""
        self.write(None, text=json.dumps(self.fixture(), indent=4))
        self.assertEqual(self.errors(), ["conformance/fixtures/demo/addNumbers.json: not in canonical form "
                                         "(sorted keys, two-space indent, one trailing newline)"])

    def test_text_normalisation(self):
        """conformance R3: a string with a carriage return, or not in NFC, fails."""
        data = self.fixture()
        data["cases"][0]["description"] = "line\r\nnext e\u0301"
        self.write(data)
        self.assertEqual(self.errors(), [
            "conformance/fixtures/demo/addNumbers.json: /cases/0/description: carriage return in text",
            "conformance/fixtures/demo/addNumbers.json: /cases/0/description: text not in Unicode NFC"])

    def test_float_precision(self):
        """conformance R3: a number with more than 9 decimals fails; NaN is refused."""
        data = self.fixture()
        data["cases"][0]["expected"] = {"sum": 0.1234567891}
        self.write(data)
        self.assertEqual(self.errors(), ["conformance/fixtures/demo/addNumbers.json: /cases/0/expected/sum: "
                                         "0.1234567891 has more than 9 decimals"])
        self.write(None, text=conformance.canonical(self.fixture()).replace('"sum": 4', '"sum": NaN'))
        self.assertIn("not valid JSON: NaN is not allowed", self.errors()[0])

    def test_unordered_list_must_be_sorted(self):
        """conformance R3: a list named in `unordered` holds numbers or strings, sorted ascending."""
        data = self.fixture(unordered=["days", "groups/*/members"])
        data["cases"][0]["expected"] = {"days": [2, 10], "groups": [{"members": ["b", "a"]}]}
        self.write(data)
        self.assertEqual(self.errors(), ["conformance/fixtures/demo/addNumbers.json: /cases/0/expected: "
                                         "unordered list 'groups/*/members' is not sorted"])
        data["cases"][0]["expected"] = {"days": [{"id": 2}, {"id": 10}], "groups": []}
        self.write(data)
        self.assertEqual(self.errors(), ["conformance/fixtures/demo/addNumbers.json: /cases/0/expected: "
                                         "unordered list 'days' holds values other than numbers and strings"])

    def test_unknown_feature_and_domain(self):
        """conformance R4: a feature missing from the inventories and a domain without inventory file fail."""
        data = self.fixture(domain="other")
        data["cases"][0]["features"] = ["DEM-09"]
        self.write(data, rel="other/addNumbers.json")
        self.assertEqual(self.errors(), ["conformance/fixtures/other/addNumbers.json: unknown domain other",
                                         "conformance/fixtures/other/addNumbers.json: unknown feature DEM-09"])

    def test_path_matches_domain_and_function(self):
        """conformance R4: a file must sit at <domain>/<function>.json."""
        self.write(self.fixture(), rel="demo/add.json")
        self.assertEqual(self.errors(),
                         ["conformance/fixtures/demo/add.json: expected at demo/addNumbers.json"])

    def test_duplicate_case_id(self):
        """conformance R4: case IDs are unique within a file."""
        data = self.fixture()
        data["cases"].append(copy.deepcopy(CASE))
        self.write(data)
        self.assertEqual(self.errors(),
                         ["conformance/fixtures/demo/addNumbers.json: /cases/1: duplicate case id two-plus-two"])

    def test_tolerance_names_numeric_expected_fields(self):
        """conformance R6: a tolerance must name a numeric field of an object expected output."""
        data = self.fixture()
        data["cases"][0]["expected"] = {"p50": 3, "trials": 10000, "label": "x"}
        data["cases"][0]["tolerance"] = {"p50": 1}
        self.write(data)
        self.assertEqual(self.errors(), [])
        data["cases"][0]["tolerance"] = {"p95": 1, "label": 1}
        self.write(data)
        self.assertEqual(self.errors(), [
            "conformance/fixtures/demo/addNumbers.json: /cases/0/tolerance: label is not a number of the expected output",
            "conformance/fixtures/demo/addNumbers.json: /cases/0/tolerance: p95 is not a number of the expected output"])

    def test_journal_case(self):
        """conformance R7: a journal case has the tracker state and operation in, the writes and final state out."""
        case = {"id": "close-item", "features": ["DEM-03"], "today": "2026-03-18", "description": "Closes item 1.",
                "input": {"tracker": {"items": [{"id": 1, "open": True}]},
                          "operation": {"name": "close", "parameters": {"item": 1}}},
                "expected": {"writes": [{"method": "PUT", "path": "/projects/1/items/1", "body": {"open": False}}],
                             "finalState": {"items": [{"id": 1, "open": False}]}}}
        data = self.fixture(kind="journal", cases=[case])
        self.write(data)
        self.assertEqual(self.errors(), [])
        case["expected"]["writes"][0]["path"] = "https://tracker.example.org/projects/1/items/1"
        self.write(data)
        self.assertEqual(len(self.errors()), 1)
        self.assertIn("/cases/0/expected/writes/0/path", self.errors()[0])

    def test_foreign_host_rejected(self):
        """conformance R10: a URL outside the reserved example domains fails."""
        data = self.fixture()
        data["cases"][0]["input"] = {"url": "https://tracker.example.org/x", "other": "see http://intranet.corp/y"}
        self.write(data)
        self.assertEqual(self.errors(), ["conformance/fixtures/demo/addNumbers.json: /cases/0/input/other: "
                                         "host intranet.corp is not a reserved example domain"])

    def test_coverage_report(self):
        """conformance R8: covered features, those without a case and those left for end-to-end scenarios, per
        classified domain, then the unclassified count."""
        (self.root / conformance.FEATURES).write_text(json.dumps({"DEM-01": "computes", "DEM-02": "none",
                                                                  "DEM-03": "writes", "DEM-04": "scenario",
                                                                  "DEM-05": "dropped"}))
        self.write(self.fixture())
        self.assertEqual(conformance.coverage(self.root), [
            "conformance coverage: features that compute or write, with at least one case",
            "  demo (DEM): 1 of 3 covered; left for end-to-end scenarios: DEM-03, DEM-04; dropped: DEM-05",
            "  not classified yet: 0 domains, 0 features (conformance/features.json)"])
        (self.root / conformance.FIXTURES / "demo/addNumbers.json").unlink()
        self.assertEqual(conformance.coverage(self.root)[1],
                         "  demo (DEM): 0 of 3 covered; without a case: DEM-01; left for end-to-end scenarios: DEM-03, "
                         "DEM-04; dropped: DEM-05")
        (self.root / conformance.FEATURES).unlink()
        self.assertEqual(conformance.coverage(self.root)[1:],
                         ["  not classified yet: 1 domains, 5 features (conformance/features.json)"])

    def test_features_file_checked(self):
        """conformance R8: the classification names existing features with a known class."""
        (self.root / conformance.FEATURES).write_text(json.dumps({"DEM-01": "display", "DEM-07": "none"}))
        self.assertEqual(self.errors(), ["conformance/features.json: unknown feature DEM-07",
                                         "conformance/features.json: DEM-01: class must be one of computes, "
                                         "writes, scenario, none, dropped"])

    def test_committed_tree_is_valid(self):
        """conformance R2: the committed fixtures and classification pass the check."""
        self.assertEqual(conformance.check(REPO)[0], [])


if __name__ == "__main__":
    unittest.main()

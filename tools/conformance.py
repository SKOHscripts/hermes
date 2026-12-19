"""Checks of the conformance fixtures and their coverage of the inventory (docs/spec/conformance.md).

    python3 tools/conformance.py check      # validate conformance/fixtures/ (exit 1 on any error)
    python3 tools/conformance.py coverage   # report the features without a case (always exit 0)
"""
from __future__ import annotations

import json
import pathlib
import re
import sys
import unicodedata
from decimal import Decimal

ROOT = pathlib.Path(__file__).resolve().parents[1]
SCHEMA = "conformance/fixture.schema.json"
FIXTURES = "conformance/fixtures"
FEATURES = "conformance/features.json"
INVENTORY = "docs/inventory"

# The subset of JSON Schema the validator enforces (R5): any other keyword fails the check.
KEYWORDS = {"$schema", "$id", "$defs", "$ref", "title", "description", "type", "properties", "required",
            "additionalProperties", "items", "minItems", "enum", "const", "pattern", "minimum", "oneOf"}
CLASSES = ("computes", "writes", "scenario", "none", "dropped")
END_TO_END = ("writes", "scenario")  # proven by a journal case, not by a function case
EXAMPLE_HOSTS = ("example.org", "example.com", "example.net")  # RFC 2606 names reserved for documentation
ROW_RE = re.compile(r"^\| ([A-Z]{3}-\d{2}) \|", re.MULTILINE)
URL_RE = re.compile(r"\b[a-z][a-z0-9+.-]*://([^/\s:?#\"]+)", re.IGNORECASE)
MAX_DECIMALS = 9


def canonical(value) -> str:
    """The one serialisation a fixture file may have (R3)."""
    return json.dumps(value, ensure_ascii=False, indent=2, sort_keys=True) + "\n"


def inventory(root: pathlib.Path) -> dict[str, list[str]]:
    """Inventory file stem (the domain) → its feature IDs, in table order."""
    return {p.stem: ROW_RE.findall(p.read_text(encoding="utf-8"))
            for p in sorted((root / INVENTORY).glob("*.md"))}


# -- schema subset

def schema_keyword_errors(schema, where: str = "#") -> list[str]:
    if not isinstance(schema, dict):
        return []
    errors = [f"unsupported schema keyword {k} at {where}" for k in sorted(schema) if k not in KEYWORDS]
    for key in ("properties", "$defs"):
        for name, sub in schema.get(key, {}).items():
            errors += schema_keyword_errors(sub, f"{where}/{key}/{name}")
    for key in ("items", "additionalProperties"):
        errors += schema_keyword_errors(schema.get(key), f"{where}/{key}")
    for i, sub in enumerate(schema.get("oneOf", [])):
        errors += schema_keyword_errors(sub, f"{where}/oneOf/{i}")
    return errors


def _is_type(value, name: str) -> bool:
    number = isinstance(value, (int, float)) and not isinstance(value, bool)
    return {"object": isinstance(value, dict), "array": isinstance(value, list), "string": isinstance(value, str),
            "integer": number and isinstance(value, int), "number": number, "boolean": isinstance(value, bool),
            "null": value is None}[name]


def validate(value, schema: dict, root: dict, where: str = "") -> list[str]:
    """Errors of [value] against [schema], each prefixed with the JSON path of the offending value."""
    at = where or "/"
    if "$ref" in schema:
        schema = root["$defs"][schema["$ref"].removeprefix("#/$defs/")]
    if "type" in schema:
        types = schema["type"] if isinstance(schema["type"], list) else [schema["type"]]
        if not any(_is_type(value, t) for t in types):
            return [f"{at}: expected {' or '.join(types)}"]
    errors: list[str] = []
    if "const" in schema and value != schema["const"]:
        errors.append(f"{at}: must be {json.dumps(schema['const'])}")
    if "enum" in schema and value not in schema["enum"]:
        errors.append(f"{at}: expected one of {', '.join(map(str, schema['enum']))}")
    if "pattern" in schema and isinstance(value, str) and not re.search(schema["pattern"], value):
        errors.append(f"{at}: {json.dumps(value, ensure_ascii=False)} does not match {schema['pattern']}")
    if "minimum" in schema and _is_type(value, "number") and value < schema["minimum"]:
        errors.append(f"{at}: below {schema['minimum']}")
    if isinstance(value, dict):
        for name in schema.get("required", []):
            if name not in value:
                errors.append(f"{at}: missing {name}")
        properties = schema.get("properties", {})
        extra = schema.get("additionalProperties", True)
        for name, item in value.items():
            if name in properties:
                errors += validate(item, properties[name], root, f"{where}/{name}")
            elif extra is False:
                errors.append(f"{at}: unexpected {name}")
            elif isinstance(extra, dict):
                errors += validate(item, extra, root, f"{where}/{name}")
    if isinstance(value, list):
        if len(value) < schema.get("minItems", 0):
            errors.append(f"{at}: needs at least {schema['minItems']} item(s)")
        if "items" in schema:
            for i, item in enumerate(value):
                errors += validate(item, schema["items"], root, f"{where}/{i}")
    if "oneOf" in schema:
        results = [validate(value, sub, root, where) for sub in schema["oneOf"]]
        matches = sum(not r for r in results)
        if matches == 0:
            # The closest branch says what is wrong: one whose discriminating `const` holds, with fewest errors.
            errors += min(results, key=lambda r: (any(": must be " in e for e in r), len(r)))
        elif matches > 1:
            errors.append(f"{at}: matches {matches} branches of oneOf")
    return errors


# -- normalisation rules (R3, R10)

def _reject_constant(name: str):
    raise ValueError(f"{name} is not allowed")


def _walk(value, where: str = ""):
    """(JSON path, value) of every key and value, depth first."""
    yield where or "/", value
    if isinstance(value, dict):
        for k, v in value.items():
            yield f"{where}/{k}", k
            yield from _walk(v, f"{where}/{k}")
    elif isinstance(value, list):
        for i, v in enumerate(value):
            yield from _walk(v, f"{where}/{i}")


def value_errors(data) -> list[str]:
    errors = []
    for where, v in _walk(data):
        if isinstance(v, str):
            if "\r" in v:
                errors.append(f"{where}: carriage return in text")
            if unicodedata.normalize("NFC", v) != v:
                errors.append(f"{where}: text not in Unicode NFC")
            for host in URL_RE.findall(v):
                host = host.lower()
                if not any(host == d or host.endswith("." + d) for d in EXAMPLE_HOSTS):
                    errors.append(f"{where}: host {host} is not a reserved example domain")
        elif isinstance(v, float) and -Decimal(repr(v)).as_tuple().exponent > MAX_DECIMALS:
            errors.append(f"{where}: {v!r} has more than {MAX_DECIMALS} decimals")
    return errors


def _sort_key(v):
    """Numbers by value, then strings by code point (R3)."""
    return (0, v, "") if isinstance(v, (int, float)) else (1, 0, v)


def _at_path(value, parts: list[str]):
    """Values at a path of `unordered`: keys separated by "/", "*" for every element of a list."""
    if not parts:
        yield value
    elif parts[0] == "*" and isinstance(value, list):
        for item in value:
            yield from _at_path(item, parts[1:])
    elif isinstance(value, dict) and parts[0] in value:
        yield from _at_path(value[parts[0]], parts[1:])


def case_errors(data: dict) -> list[str]:
    errors, seen = [], set()
    paths = data.get("unordered", [])
    for i, case in enumerate(data["cases"]):
        where = f"/cases/{i}"
        if case["id"] in seen:
            errors.append(f"{where}: duplicate case id {case['id']}")
        seen.add(case["id"])
        for path in paths:
            for found in _at_path(case["expected"], [p for p in path.split("/") if p]):
                if not isinstance(found, list):
                    errors.append(f"{where}/expected: unordered path {path!r} is not a list")
                elif not all(isinstance(v, (int, float, str)) and not isinstance(v, bool) for v in found):
                    # A replay could not reproduce an order of objects: such results are written sorted by ID.
                    errors.append(f"{where}/expected: unordered list {path!r} holds values other than numbers "
                                  "and strings")
                elif found != sorted(found, key=_sort_key):
                    errors.append(f"{where}/expected: unordered list {path!r} is not sorted")
        tolerance = case.get("tolerance")
        if tolerance is not None:
            expected = case["expected"]
            if not isinstance(expected, dict):
                errors.append(f"{where}/tolerance: the expected output is not an object")
                continue
            for name in tolerance:
                if not _is_type(expected.get(name), "number"):
                    errors.append(f"{where}/tolerance: {name} is not a number of the expected output")
    return errors


# -- commands

def check(root: pathlib.Path = ROOT) -> tuple[list[str], int, int]:
    """(errors, fixture files, cases) of the fixture tree under [root]."""
    schema = json.loads((root / SCHEMA).read_text(encoding="utf-8"))
    errors = [f"{SCHEMA}: {e}" for e in schema_keyword_errors(schema)]
    if errors:
        return errors, 0, 0
    domains = inventory(root)
    known = {fid for ids in domains.values() for fid in ids}
    errors += features_errors(root, known)
    files = sorted((root / FIXTURES).rglob("*.json")) if (root / FIXTURES).is_dir() else []
    cases = 0
    for file in files:
        rel = file.relative_to(root).as_posix()
        text = file.read_text(encoding="utf-8")
        try:
            data = json.loads(text, parse_constant=_reject_constant)
        except ValueError as e:
            errors.append(f"{rel}: not valid JSON: {e}")
            continue
        found = validate(data, schema, schema)
        if found:
            errors += [f"{rel}: {e}" for e in found]
            continue
        cases += len(data["cases"])
        found = value_errors(data) + case_errors(data)
        if text != canonical(data):
            found.append("not in canonical form (sorted keys, two-space indent, one trailing newline)")
        expected_at = f"{data['domain']}/{data['function']}.json"
        if file.relative_to(root / FIXTURES).as_posix() != expected_at:
            found.append(f"expected at {expected_at}")
        if data["domain"] not in domains:
            found.append(f"unknown domain {data['domain']}")
        cited = [f for case in data["cases"] for f in case["features"]]
        cited += [f for item in data.get("excluded", []) for f in item["features"]]
        found += [f"unknown feature {f}" for f in sorted(set(cited) - known)]
        errors += [f"{rel}: {e}" for e in found]
    return errors, len(files), cases


def read_features(root: pathlib.Path) -> dict:
    path = root / FEATURES
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else {}


def features_errors(root: pathlib.Path, known: set[str]) -> list[str]:
    try:
        classes = read_features(root)
    except ValueError as e:
        return [f"{FEATURES}: not valid JSON: {e}"]
    if not isinstance(classes, dict):
        return [f"{FEATURES}: expected an object"]
    errors = [f"{FEATURES}: unknown feature {fid}" for fid in sorted(set(classes) - known)]
    errors += [f"{FEATURES}: {fid}: class must be one of {', '.join(CLASSES)}"
               for fid, c in sorted(classes.items()) if c not in CLASSES]
    return errors


def coverage(root: pathlib.Path = ROOT) -> list[str]:
    """Report lines: per classified domain, its features that compute or write, those without a case and those left
    for end-to-end scenarios."""
    classes = read_features(root)
    cited: set[str] = set()
    if (root / FIXTURES).is_dir():
        for file in (root / FIXTURES).rglob("*.json"):
            try:
                data = json.loads(file.read_text(encoding="utf-8"))
                cited |= {f for case in data["cases"] for f in case["features"]}
            except (ValueError, KeyError, TypeError):
                continue  # `check` reports it
    lines = ["conformance coverage: features that compute or write, with at least one case"]
    unclassified_domains = unclassified = 0
    for domain, ids in inventory(root).items():
        unclassified += sum(fid not in classes for fid in ids)
        if not any(fid in classes for fid in ids):
            unclassified_domains += 1
            continue
        needed = [fid for fid in ids if classes.get(fid, "none") not in ("none", "dropped")]
        dropped = [fid for fid in ids if classes.get(fid) == "dropped"]
        missing = [fid for fid in needed if fid not in cited]
        gaps = [fid for fid in missing if classes[fid] not in END_TO_END]
        later = [fid for fid in missing if classes[fid] in END_TO_END]
        prefix = ids[0][:3]
        lines.append(f"  {domain} ({prefix}): {len(needed) - len(missing)} of {len(needed)} covered"
                     + (f"; without a case: {', '.join(gaps)}" if gaps else "")
                     + (f"; left for end-to-end scenarios: {', '.join(later)}" if later else "")
                     + (f"; dropped: {', '.join(dropped)}" if dropped else ""))
    lines.append(f"  not classified yet: {unclassified_domains} domains, {unclassified} features ({FEATURES})")
    return lines


def main(argv: list[str]) -> int:
    if argv[1:] == ["check"]:
        errors, files, cases = check()
        for e in errors:
            print(e)
        if not errors:
            print(f"conformance: {files} fixture files, {cases} cases, valid.")
        return 1 if errors else 0
    if argv[1:] == ["coverage"]:
        print("\n".join(coverage()))
        return 0
    print(__doc__.strip(), file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))

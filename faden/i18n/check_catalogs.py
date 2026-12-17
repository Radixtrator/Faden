#!/usr/bin/env python3
"""Checks the AI-translated catalogs (app/src/main/resources/i18n/<code>.txt) against the strings the app looks up.

For each catalog, reports:
  - missing:      looked up but not translated (the app shows English)
  - unused:       translated but never looked up
  - placeholders: the translation uses different {0}/{1} than the English
  - forms:        a plural has the wrong number of forms for the language
  - format:       a line the parser would skip or misread

  python3 faden/i18n/check_catalogs.py [code …]     check all catalogs, or the named ones
  python3 faden/i18n/check_catalogs.py --template   print every looked-up string as an untranslated catalog, in the
                                                    German catalog's order, with the German and the calling file as
                                                    context comments (the starting point for a new language)
Exits non-zero if anything is found.
"""
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from check_german import ROOT, I18N, STR, T_CALL, TC_CALL, TN_CALL, ENTRY, PLURAL, ENUM_ENTRY, PH, TEMPLATE, unescape  # noqa: E402

CATALOGS = Path(__file__).resolve().parent.parent / "app/src/main/resources/i18n"
# Plural forms each language's catalog gives, matching pluralForm() in I18n.kt.
FORMS = {"ja": 1, "pl": 3, "ru": 3}


def looked_up():
    strings, plurals, enums = {}, {}, {}
    for f in sorted(ROOT.rglob("*.kt")):
        if f.parent == I18N:
            continue
        rel = str(f.relative_to(ROOT))
        src = f.read_text(encoding="utf8")
        for m in T_CALL.finditer(src):
            if not TEMPLATE.search(m.group(1)):
                strings.setdefault(unescape(m.group(1)), rel)
        for m in TC_CALL.finditer(src):
            strings.setdefault(unescape(m.group(1)) + ':' + unescape(m.group(2)), rel)
        if re.search(r'get\(\)\s*=\s*t\(\w+\)', src):
            for line in src.splitlines():
                if ENUM_ENTRY.match(line):
                    for s in re.findall(STR, line):
                        if re.search(r'[A-Za-z]', s) and not TEMPLATE.search(s):
                            enums.setdefault(unescape(s), rel)
        for m in TN_CALL.finditer(src):
            plurals.setdefault(unescape(m.group(2)), (unescape(m.group(1)), rel))
    return strings, plurals, enums


def german():
    """German entries in file order, (key, german) and (key, (one, other)), with the area comments before them."""
    items = []
    for f in sorted(I18N.glob("German*.kt")):
        if f.name == "German.kt":
            continue
        for line in f.read_text(encoding="utf8").splitlines():
            if m := PLURAL.match(line):
                items.append(("plural", unescape(m.group(1)), (unescape(m.group(2)), unescape(m.group(3)))))
            elif m := ENTRY.match(line):
                items.append(("string", unescape(m.group(1)), unescape(m.group(2))))
            elif line.strip().startswith("//"):
                items.append(("comment", line.strip()[2:].strip(), None))
    return items


def esc(s):
    return s.replace("\\", "\\\\").replace("\n", "\\n")


def template():
    strings, plurals, enums = looked_up()
    out = ["# Faden's English source, one entry per string the app looks up. Translate the line under each `> ` key;",
           "# a `>> ` plural takes one line per form. `# de:` is the German, `# in:` the file that uses it: context only.", ""]
    seen = set()
    for kind, key, val in german():
        if kind == "comment":
            out += [f"## {key}", ""]
        elif kind == "string" and (key in strings or key in enums) and key not in seen:
            seen.add(key)
            out += [f"# in: {strings.get(key) or enums[key]}", f"# de: {esc(val)}", f"> {esc(key)}", esc(key), ""]
        elif kind == "plural" and key in plurals and key not in seen:
            seen.add(key)
            one, rel = plurals[key]
            out += [f"# in: {rel} (singular: {one})", f"# de: {esc(val[0])} / {esc(val[1])}", f">> {esc(key)}", esc(one), esc(key), ""]
    for key, rel in strings.items():
        if key not in seen:
            out += [f"# in: {rel} (no German yet)", f"> {esc(key)}", esc(key), ""]
    print("\n".join(out))


def parse(path, problems):
    strings, plurals = {}, {}
    lines = path.read_text(encoding="utf8").split("\n")
    i = 0
    while i < len(lines):
        line = lines[i]
        if line.startswith(">> "):
            key = unescape_cat(line[3:])
            forms = []
            i += 1
            while i < len(lines) and lines[i].strip():
                forms.append(unescape_cat(lines[i]))
                i += 1
            plurals[key] = forms
        elif line.startswith("> "):
            key = unescape_cat(line[2:])
            val = lines[i + 1] if i + 1 < len(lines) else ""
            if not val or val.startswith(("> ", ">> ")):
                problems.append(f"format: {path.name}:{i + 1}: \"{key}\" has no translation line")
                i += 1
                continue
            if key in strings:
                problems.append(f"format: {path.name}:{i + 1}: \"{key}\" appears twice")
            strings[key] = unescape_cat(val)
            i += 2
        else:
            if line.strip() and not line.startswith("#"):
                problems.append(f"format: {path.name}:{i + 1}: stray line \"{line[:60]}\"")
            i += 1
    return strings, plurals


def unescape_cat(s):
    return re.sub(r'\\([n\\])', lambda m: "\n" if m.group(1) == "n" else "\\", s)


def check(codes):
    strings, plurals, enums = looked_up()
    problems = []
    paths = [CATALOGS / f"{c}.txt" for c in codes] if codes else sorted(CATALOGS.glob("*.txt"))
    for path in paths:
        code = path.stem
        got, got_plurals = parse(path, problems)
        for key, rel in strings.items():
            if key not in got:
                problems.append(f"missing: {code}: {rel}: \"{key}\"")
            elif sorted(PH.findall(key)) != sorted(PH.findall(got[key])):
                problems.append(f"placeholders: {code}: \"{key}\" -> \"{got[key]}\"")
        for key, (one, rel) in plurals.items():
            forms = got_plurals.get(key)
            if forms is None:
                problems.append(f"missing plural: {code}: {rel}: \"{key}\"")
                continue
            if len(forms) != FORMS.get(code, 2):
                problems.append(f"forms: {code}: \"{key}\" has {len(forms)}, needs {FORMS.get(code, 2)}")
            for form in forms:
                if set(PH.findall(form)) != set(PH.findall(key)):
                    problems.append(f"placeholders: {code}: plural \"{key}\" -> \"{form}\"")
        for key in got:
            if key not in strings and key not in enums:
                problems.append(f"unused: {code}: \"{key}\"")
        for key in got_plurals:
            if key not in plurals:
                problems.append(f"unused plural: {code}: \"{key}\"")
        print(f"{code}: {len(got)} strings, {len(got_plurals)} plurals", file=sys.stderr)
    for p in problems:
        print(p)
    print(f"{len(strings)} strings, {len(plurals)} plurals looked up; {len(problems)} problems", file=sys.stderr)
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    if "--template" in sys.argv:
        template()
    else:
        check([a for a in sys.argv[1:] if not a.startswith("--")])

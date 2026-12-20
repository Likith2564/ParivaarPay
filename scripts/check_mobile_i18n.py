#!/usr/bin/env python3
"""Mobile i18n guard (PRODUCT.md §8.7).

Fails CI when:
  * a localized `strings.xml` key is missing from `values-hi`, or placeholders
    (`%1$s`, `%1$d`, ...) differ between English and Hindi;
  * UI code in `mobile/composeApp/src/commonMain` hard-codes a user-facing
    string literal instead of going through Compose resources.
"""
from __future__ import annotations

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
MOBILE = ROOT / "mobile"
COMPOSE_RES = MOBILE / "composeApp" / "src" / "commonMain" / "composeResources"
ANDROID_RES = MOBILE / "androidApp" / "src" / "main" / "res"

STRING_RE = re.compile(r'<string name="([^"]+)">(.*?)</string>', re.S)
PLACEHOLDER_RE = re.compile(r"%(?:\d+\$)?[sd]")

# Literal strings handed to user-visible parameters must go through resources.
HARDCODED_RES = [
    ("Text(\"...\")", re.compile(r'\bText\(\s*"([^"\n]*[A-Za-z][^"\n]*)"')),
    ("text = \"...\"", re.compile(r'\btext\s*=\s*"([^"\n]*[A-Za-z][^"\n]*)"')),
    ("contentDescription = \"...\"", re.compile(r'\bcontentDescription\s*=\s*"([^"\n]*[A-Za-z][^"\n]*)"')),
    ("stringResource(\"...\")", re.compile(r'\bstringResource\(\s*"([^"\n]*)"')),
]


def parse_strings(path: pathlib.Path) -> dict[str, str]:
    text = path.read_text(encoding="utf-8")
    return {m.group(1): m.group(2) for m in STRING_RE.finditer(text)}


def check_locale_pair(label: str, base_path: pathlib.Path, hi_path: pathlib.Path) -> list[str]:
    errors: list[str] = []
    if not base_path.exists():
        return [f"{label}: missing {base_path}"]
    if not hi_path.exists():
        return [f"{label}: missing {hi_path}"]
    base = parse_strings(base_path)
    hi = parse_strings(hi_path)
    if not base:
        errors.append(f"{label}: no <string> entries found in {base_path}")
    for key in sorted(set(base) - set(hi)):
        errors.append(f"{label}: key '{key}' missing in {hi_path.name}")
    for key in sorted(set(hi) - set(base)):
        errors.append(f"{label}: key '{key}' not present in English strings.xml")
    for key in sorted(set(base) & set(hi)):
        a = sorted(PLACEHOLDER_RE.findall(base[key]))
        b = sorted(PLACEHOLDER_RE.findall(hi[key]))
        if a != b:
            errors.append(f"{label}: placeholders for '{key}' differ (en={a}, hi={b})")
        if not base[key].strip():
            errors.append(f"{label}: '{key}' is empty")
        if not hi[key].strip():
            errors.append(f"{label}: Hindi '{key}' is empty")
    return errors


def check_hardcoded_strings() -> list[str]:
    errors: list[str] = []
    src = MOBILE / "composeApp" / "src" / "commonMain" / "kotlin"
    if not src.exists():
        return [f"missing {src}"]
    for path in sorted(src.rglob("*.kt")):
        text = path.read_text(encoding="utf-8")
        rel = path.relative_to(ROOT)
        for line_no, line in enumerate(text.splitlines(), start=1):
            stripped = line.strip()
            if stripped.startswith("//") or stripped.startswith("*"):
                continue
            for label, pattern in HARDCODED_RES:
                for match in pattern.finditer(line):
                    value = match.group(1)
                    # Interpolations render resources/values; only flag fixed
                    # text that would bypass translation.
                    literal = re.sub(r"\$\{[^}]*\}", "", value)
                    literal = re.sub(r"\$[A-Za-z_][A-Za-z0-9_]*", "", literal)
                    literal = re.sub(r"\\(u[0-9A-Fa-f]{4}|.)", "", literal)
                    if not re.search(r"[A-Za-z]", literal):
                        continue
                    errors.append(f"{rel}:{line_no}: hard-coded user string ({label}): {match.group(0)!r}")
    return errors


def main() -> int:
    errors: list[str] = []
    errors += check_locale_pair(
        "composeApp",
        COMPOSE_RES / "values" / "strings.xml",
        COMPOSE_RES / "values-hi" / "strings.xml",
    )
    errors += check_locale_pair(
        "composeApp-kn",
        COMPOSE_RES / "values" / "strings.xml",
        COMPOSE_RES / "values-kn" / "strings.xml",
    )
    errors += check_locale_pair(
        "androidApp",
        ANDROID_RES / "values" / "strings.xml",
        ANDROID_RES / "values-hi" / "strings.xml",
    )
    errors += check_locale_pair(
        "androidApp-kn",
        ANDROID_RES / "values" / "strings.xml",
        ANDROID_RES / "values-kn" / "strings.xml",
    )
    errors += check_hardcoded_strings()
    if errors:
        print("Mobile i18n check failed:", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1
    print("Mobile i18n check passed (en/hi key + placeholder parity, no hard-coded UI strings).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

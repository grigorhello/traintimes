#!/usr/bin/env python3
"""Writes the Android app's strings from the iPhone's copy (TT-298), so the two apps say the same words.

    python3 scripts/make-android-strings.py           # writes android/app/src/main/res/values/strings.xml
    python3 scripts/make-android-strings.py --check   # fails when that file differs from what it would write (CI)

The source is design/handoff/Localizable.strings, the one copy the iPhone's Resources/en-CA.lproj file mirrors. Each key
keeps its name with its dots made underscores ("onboard.notOnIt" is R.string.onboard_notOnIt); "%@" becomes "%s", "%d"
stays, a string with two or more values numbers them ("%@ to %@" is "%1$s to %2$s", the order the iPhone reads them in,
as Android asks), and the emoji and the comments come along. Strings only the Android app has live in
strings_android.xml beside it. Change the handoff file, run this script and commit both in the same PR.
"""
import os
import re
import sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
SOURCE = os.path.join(ROOT, "design", "handoff", "Localizable.strings")
TARGET = os.path.join(ROOT, "android", "app", "src", "main", "res", "values", "strings.xml")

# A printf specifier as the iPhone's strings write them: optional position, flags, width, precision, length, conversion.
SPECIFIER = re.compile(r"%(?:(\d+)\$)?([-+ 0#']*)(\d*)(\.\d+)?(hh|h|ll|l|q|z|t|j)?([@dDiuUxXoOfFeEgGcCsS%])")
CONVERSIONS = {"@": "s", "s": "s", "S": "s", "d": "d", "D": "d", "i": "d", "u": "d", "U": "d", "x": "x", "X": "X",
               "o": "o", "O": "o", "f": "f", "F": "f", "e": "e", "E": "E", "g": "g", "G": "G", "c": "c", "C": "c"}


class StringsError(Exception):
    pass


def parse(text):
    """Returns the file as a list of ("comment", text) and ("string", key, value) items, in order."""
    items, i, n = [], 0, len(text)

    def quoted(at):
        if text[at] != '"':
            raise StringsError(f"expected a quoted string at line {text.count(chr(10), 0, at) + 1}")
        out, j = [], at + 1
        while j < n and text[j] != '"':
            if text[j] == "\\":
                j += 1
                c = text[j]
                if c in "Uu":
                    out.append(chr(int(text[j + 1:j + 5], 16)))
                    j += 5
                    continue
                out.append({"n": "\n", "t": "\t", "r": "\r", '"': '"', "\\": "\\", "'": "'"}.get(c, c))
            else:
                out.append(text[j])
            j += 1
        if j >= n:
            raise StringsError("a string never ends")
        return "".join(out), j + 1

    while i < n:
        if text[i].isspace():
            i += 1
        elif text.startswith("/*", i):
            end = text.index("*/", i)
            items.append(("comment", text[i + 2:end]))
            i = end + 2
        elif text.startswith("//", i):
            end = text.find("\n", i)
            end = n if end < 0 else end
            items.append(("comment", text[i + 2:end]))
            i = end
        else:
            key, i = quoted(i)
            while text[i].isspace():
                i += 1
            if text[i] != "=":
                raise StringsError(f'expected "=" after "{key}"')
            i += 1
            while text[i].isspace():
                i += 1
            value, i = quoted(i)
            while text[i].isspace():
                i += 1
            if text[i] != ";":
                raise StringsError(f'expected ";" after "{key}"')
            i += 1
            items.append(("string", key, value))
    return items


def android_name(key):
    name = key.replace(".", "_")
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*", name):
        raise StringsError(f'"{key}" makes no Android resource name')
    return name


def android_format(key, value):
    """Rewrites the iPhone's specifiers for Android: %@ is %s, and two or more values are numbered."""
    found = [m for m in SPECIFIER.finditer(value) if m.group(6) != "%"]
    positional = [m for m in found if m.group(1)]
    if positional and len(positional) != len(found):
        raise StringsError(f'"{key}" mixes numbered and unnumbered values')
    stray = re.sub(SPECIFIER, "", value)
    if "%" in stray:
        raise StringsError(f'"{key}" has a "%" that is not a value; write "%%"')
    numbers = len(found) > 1
    counter = iter(range(1, len(found) + 1))

    def rewrite(m):
        position, flags, width, precision, _, conversion = m.groups()
        if conversion == "%":
            return "%%"
        if numbers and not position:
            position = str(next(counter))
        flags = flags.replace("'", "")
        return "%" + (position + "$" if position else "") + flags + width + (precision or "") + CONVERSIONS[conversion]

    return SPECIFIER.sub(rewrite, value)


def android_text(value):
    """Escapes a value for a <string> element, so Android reads back exactly these characters."""
    out = []
    for index, c in enumerate(value):
        if c == "\\":
            out.append("\\\\")
        elif c == "'":
            out.append("\\'")
        elif c == '"':
            out.append('\\"')
        elif c == "\n":
            out.append("\\n")
        elif c == "\t":
            out.append("\\t")
        elif c == "&":
            out.append("&amp;")
        elif c == "<":
            out.append("&lt;")
        elif c == ">":
            out.append("&gt;")
        elif c in "@?" and index == 0:
            out.append("\\" + c)
        elif c == " " and (index == 0 or index == len(value) - 1 or value[index - 1] == " "):
            out.append("\\u0020")   # Android trims and folds spaces; these are kept
        elif c in "\u00a0\u202f\u2007" or ord(c) < 0x20:
            out.append(f"\\u{ord(c):04X}")
        else:
            out.append(c)
    return "".join(out)


def xml_comment(text):
    lines = [line.strip() for line in text.strip().splitlines()]
    body = "\n         ".join(line.replace("--", "‐‐") for line in lines if line)
    return f"    <!-- {body} -->"


def render(items):
    names = {}
    out = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- Written by scripts/make-android-strings.py from design/handoff/Localizable.strings (TT-298). Do not edit:",
        "     change the handoff file, run the script and commit both. The Android app's own strings are in",
        "     strings_android.xml. Many strings are the iPhone's alone, and its counts read the same for one and many",
        "     (\"%d min\"), so lint's unused and plurals warnings are off. -->",
        '<resources xmlns:tools="http://schemas.android.com/tools" tools:ignore="UnusedResources,PluralsCandidate">',
    ]
    for item in items:
        if item[0] == "comment":
            out.append(xml_comment(item[1]))
            continue
        _, key, value = item
        name = android_name(key)
        if name in names:
            raise StringsError(f'"{key}" and "{names[name]}" both make {name}')
        names[name] = key
        out.append(f'    <string name="{name}">{android_text(android_format(key, value))}</string>')
    out.append("</resources>")
    return "\n".join(out) + "\n"


def main():
    check = "--check" in sys.argv[1:]
    with open(SOURCE, encoding="utf-8") as f:
        try:
            xml = render(parse(f.read()))
        except StringsError as error:
            sys.exit(f"::error file=design/handoff/Localizable.strings::{error}")
    relative = os.path.relpath(TARGET, ROOT)
    if check:
        current = open(TARGET, encoding="utf-8").read() if os.path.exists(TARGET) else ""
        if current != xml:
            sys.exit(f"::error file={relative}::{relative} differs from design/handoff/Localizable.strings. "
                     "Run python3 scripts/make-android-strings.py and commit the result.")
        print("Android strings match the handoff.")
        return
    with open(TARGET, "w", encoding="utf-8") as f:
        f.write(xml)
    print(f"Wrote {relative}.")


if __name__ == "__main__":
    main()

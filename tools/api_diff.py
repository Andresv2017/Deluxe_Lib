#!/usr/bin/env python3
"""
API compatibility check between two DeluxeLib jars.

    python tools/api_diff.py <previous-release.jar> <new.jar>

Lists every public or protected class, method, field and constructor of the previous release that is
missing or has a different signature in the new jar (javap -protected on both). Those are breaking
changes: a mod compiled against the previous release can crash against the new one with
NoSuchMethodError / NoSuchFieldError / NoClassDefFoundError.

Exit code: 0 = no breaking change (additions only), 1 = breaking changes, 2 = usage / tool error.

What it cannot see (check those by hand, see docs/VERSIONING.md): behaviour changes, changed
defaults, mixin targets, network packet formats, config keys and datapack JSON formats.
Needs a JDK (javap) on PATH or in JAVA_HOME.
"""
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

ROOT_PACKAGE = "net/darkblade/deluxelib/"
DECL = re.compile(r'^(?:(?:public|protected|private|abstract|final|static|sealed|non-sealed|strictfp)\s+)*'
                  r'(class|interface|enum|record|@interface)\s+([\w.$]+)')


def javap_path():
    home = os.environ.get("JAVA_HOME")
    if home:
        for name in ("javap.exe", "javap"):
            candidate = os.path.join(home, "bin", name)
            if os.path.isfile(candidate):
                return candidate
    found = shutil.which("javap")
    if not found:
        sys.exit("api_diff: javap not found (install a JDK or set JAVA_HOME)")
    return found


def api_of(jar, javap, workdir):
    out = os.path.join(workdir, os.path.basename(jar) + ".d")
    with zipfile.ZipFile(jar) as z:
        classes = [n for n in z.namelist() if n.startswith(ROOT_PACKAGE) and n.endswith(".class")]
        z.extractall(out, classes)
    names = sorted(c[:-len(".class")].replace("/", ".") for c in classes)
    api = {}
    # In batches: one javap per class is slow, one for all can exceed the command-line limit.
    for i in range(0, len(names), 60):
        batch = names[i:i + 60]
        text = subprocess.run([javap, "-protected", "-cp", out, *batch], capture_output=True, text=True,
                              encoding="utf-8", errors="replace", check=True).stdout
        current = None
        for line in text.splitlines():
            if line.startswith("Compiled from"):
                continue
            match = DECL.match(line)
            if match:
                current = match.group(2)
                # The declaration line itself is API too (a class turned final, an interface turned class).
                api[current] = {"__decl__": line.rstrip(" {")}
                continue
            stripped = line.strip()
            if current and stripped and stripped != "}" and stripped != "static {};":
                api[current][stripped] = stripped
    return api


def main():
    if len(sys.argv) != 3:
        print(__doc__)
        return 2
    old_jar, new_jar = sys.argv[1], sys.argv[2]
    for jar in (old_jar, new_jar):
        if not os.path.isfile(jar):
            print(f"api_diff: no such file: {jar}")
            return 2
    javap = javap_path()
    with tempfile.TemporaryDirectory() as work:
        old = api_of(old_jar, javap, work)
        new = api_of(new_jar, javap, work)

    breaking = []
    for cls in sorted(old):
        if cls not in new:
            breaking.append(f"CLASS REMOVED     {cls}")
            continue
        if old[cls]["__decl__"] != new[cls]["__decl__"]:
            breaking.append(f"CLASS CHANGED     {cls}\n      was: {old[cls]['__decl__']}\n      now: {new[cls]['__decl__']}")
        for member in sorted(set(old[cls]) - set(new[cls])):
            if member != "__decl__":
                breaking.append(f"MEMBER REMOVED/CHANGED  {cls} :: {member}")

    added_classes = sorted(set(new) - set(old))
    added_members = sum(len(set(new[c]) - set(old[c])) for c in new if c in old)
    print(f"Previous: {os.path.basename(old_jar)} ({len(old)} classes)")
    print(f"New:      {os.path.basename(new_jar)} ({len(new)} classes)")
    print(f"Added: {len(added_classes)} classes, {added_members} members in existing classes")
    for cls in added_classes:
        print(f"  + {cls}")
    if breaking:
        print(f"\nBREAKING: {len(breaking)} change(s). This release must bump MINOR (x.Y.0), see docs/VERSIONING.md")
        for line in breaking:
            print("  " + line)
        return 1
    print("\nOK: no public/protected API removed or changed. Compatible as a PATCH release.")
    return 0


if __name__ == "__main__":
    sys.exit(main())

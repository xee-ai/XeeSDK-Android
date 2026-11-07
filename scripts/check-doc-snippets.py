#!/usr/bin/env python3
"""Fails when a Kotlin sample in the Android docs is not the compiled one in example/.../DocSnippets*.kt.

    python3 scripts/check-doc-snippets.py <docs folder>
"""
import pathlib
import re
import sys
import textwrap

root = pathlib.Path(__file__).resolve().parents[1]
source = "\n".join(f.read_text() for f in sorted((root / "example/src/main/java/ai/xee/example").glob("DocSnippets*.kt")))
snippets = {
    m[1]: textwrap.dedent(m[2]).strip()
    for m in re.finditer(r"// snippet: ([\w-]+)\n(.*?)\n\s*// end snippet", source, re.S)
}
docs = pathlib.Path(sys.argv[1])
seen, bad = set(), []
for page in sorted(docs.glob("android-*.md")):
    for m in re.finditer(r'```kotlin snippet="([\w-]+)"\n(.*?)\n```', page.read_text(), re.S):
        seen.add(m[1])
        if m[1] not in snippets:
            bad.append(f"{page.name}: no compiled snippet {m[1]}")
        elif snippets[m[1]] != m[2].strip():
            bad.append(f"{page.name}: {m[1]} differs from the compiled one in DocSnippets*.kt")
bad += [f"unused snippet {s}" for s in sorted(set(snippets) - seen)]
print("\n".join(bad) or f"{len(seen)} doc samples match")
sys.exit(1 if bad else 0)

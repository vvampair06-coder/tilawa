#!/usr/bin/env python3
"""Verify counts/structure of bundled data. Never prints or generates Quran text."""
import json, pathlib, sys
root = pathlib.Path(__file__).resolve().parents[1]
assets = root / "app/src/main/assets"
errors = []
def load(rel):
    p = assets / rel
    if not p.exists():
        errors.append(f"MISSING {rel}")
        return None
    try:
        return json.loads(p.read_text(encoding="utf-8"))
    except Exception as e:
        errors.append(f"BAD JSON {rel}: {e}")
        return None
def check_riwaya(rel):
    d = load(rel)
    if d is None: return
    if len(d) != 6236: errors.append(f"{rel}: expected 6236 ayahs, got {len(d)}")
    surahs = {x.get("surah") for x in d}
    pages = {x.get("page") for x in d}
    if surahs != set(range(1,115)): errors.append(f"{rel}: surahs not 1..114")
    if pages != set(range(1,605)): errors.append(f"{rel}: pages not 1..604")
    if any(not str(x.get("text","")).strip() for x in d): errors.append(f"{rel}: empty text found")
    print(f"{rel}: {len(d)} ayahs, {len(surahs)} surahs, {len(pages)} pages, sajda={sum(1 for x in d if x.get('sajda'))}")
check_riwaya("quran/warsh.json")
check_riwaya("quran/hafs.json")
for rel, expected in [("quran/surahs.json",114),("quran/pages.json",604),("quran/hizb.json",60),("tafsir/tafsir.json",6236)]:
    d = load(rel)
    if d is not None:
        print(f"{rel}: {len(d)}")
        if len(d) != expected: errors.append(f"{rel}: expected {expected}, got {len(d)}")
if errors:
    print("\n".join(errors)); sys.exit(1)
print("DATA OK")

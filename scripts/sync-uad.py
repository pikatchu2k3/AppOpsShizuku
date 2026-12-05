#!/usr/bin/env python3
"""
Holt die Debloat-Liste von UAD-ng (Universal Android Debloater Next Generation, GPL-3.0) und schreibt
sie als kompaktes Asset fuer die App: app/src/main/assets/debloat/uad_lists.json

Die App selbst hat keine Internet-Berechtigung. Die Liste wird deshalb NUR hier, beim Entwickeln,
aktualisiert und mit der naechsten APK ausgeliefert. Jeder Stand ist an einen Commit-SHA gebunden,
damit die Quelle nachvollziehbar und der Build reproduzierbar bleibt (F-Droid baut aus dem Quellbaum).

Aufruf:
  scripts/sync-uad.py                  # aktueller Stand von "main"
  scripts/sync-uad.py --ref v1.3.1     # Tag oder Branch
  scripts/sync-uad.py --sha <40 hex>   # exakt dieser Commit
  scripts/sync-uad.py --input f.json --sha <40 hex>   # lokale Datei (Offline-Test)
  scripts/sync-uad.py --check          # nur pruefen, ob upstream neuer ist (Exit 1 = veraltet)

Ausgabeformat (kompakt, Schluessel kurz, leere Felder entfallen):
  {"source": ..., "repo": ..., "license": "GPL-3.0", "commit": <sha>, "fetched": <Datum>, "count": N,
   "packages": {"<pkg>": {"l": Herkunft, "r": Stufe, "d": Beschreibung, "n": [neededBy], "p": [dependencies]}}}
"""
import argparse
import datetime
import json
import re
import subprocess
import sys
import urllib.request
from pathlib import Path

REPO = "Universal-Debloater-Alliance/universal-android-debloater-next-generation"
LIST_PATH = "resources/assets/uad_lists.json"
OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/debloat/uad_lists.json"

KNOWN_REMOVAL = {"Recommended", "Advanced", "Expert", "Unsafe"}
KNOWN_LIST = {"Aosp", "Oem", "Carrier", "Google", "Misc", "Pending"}
PKG_RE = re.compile(r"^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)*$")
SHA_RE = re.compile(r"^[0-9a-f]{40}$")
MIN_ENTRIES = 1000  # Schutz gegen eine leere oder falsche Antwort


def resolve_sha(ref: str) -> str:
    # Annotierte Tags liefern zwei Zeilen: das Tag-Objekt und "<tag>^{}" = der Commit. Der Commit zaehlt.
    lines = subprocess.run(
        ["git", "ls-remote", f"https://github.com/{REPO}.git", ref, f"{ref}^{{}}"],
        check=True, capture_output=True, text=True,
    ).stdout.splitlines()
    refs = [l.split("\t") for l in lines if "\t" in l]
    peeled = [sha for sha, name in refs if name.endswith("^{}")]
    sha = peeled[0] if peeled else (refs[0][0] if refs else "")
    if not SHA_RE.match(sha):
        sys.exit(f"Konnte '{ref}' nicht zu einem Commit aufloesen.")
    return sha


def download(sha: str) -> str:
    url = f"https://raw.githubusercontent.com/{REPO}/{sha}/{LIST_PATH}"
    with urllib.request.urlopen(url, timeout=120) as r:
        return r.read().decode("utf-8")


def compact(raw: dict, sha: str, today: str) -> dict:
    pkgs = {}
    warnings = []
    for pkg, e in raw.items():
        if not PKG_RE.match(pkg):
            warnings.append(f"ungueltiger Paketname uebersprungen: {pkg!r}")
            continue
        if not isinstance(e, dict):
            warnings.append(f"kein Objekt: {pkg}")
            continue
        removal, origin = e.get("removal"), e.get("list")
        if removal not in KNOWN_REMOVAL:
            warnings.append(f"unbekannte Stufe {removal!r}: {pkg} (die App behandelt das als 'Unsafe')")
        if origin not in KNOWN_LIST:
            warnings.append(f"unbekannte Herkunft {origin!r}: {pkg}")
        item = {"l": origin or "", "r": removal or ""}
        desc = (e.get("description") or "").strip()
        if desc:
            item["d"] = desc
        for key, short in (("neededBy", "n"), ("dependencies", "p")):
            vals = sorted({v for v in (e.get(key) or []) if isinstance(v, str) and PKG_RE.match(v)})
            if vals:
                item[short] = vals
        pkgs[pkg] = item
    if len(pkgs) < MIN_ENTRIES:
        sys.exit(f"Nur {len(pkgs)} gueltige Eintraege - das sieht nicht nach der Liste aus. Abbruch.")
    for w in warnings[:20]:
        print("Warnung:", w, file=sys.stderr)
    if len(warnings) > 20:
        print(f"... und {len(warnings) - 20} weitere Warnungen", file=sys.stderr)
    return {
        "source": "UAD-ng",
        "repo": REPO,
        "license": "GPL-3.0",
        "commit": sha,
        "fetched": today,
        "count": len(pkgs),
        "packages": dict(sorted(pkgs.items())),
    }


def current_commit() -> str | None:
    try:
        return json.loads(OUT.read_text(encoding="utf-8")).get("commit")
    except (OSError, ValueError):
        return None


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--ref", default="main", help="Branch oder Tag (Standard: main)")
    ap.add_argument("--sha", help="exakter Commit (ueberschreibt --ref)")
    ap.add_argument("--input", help="lokale uad_lists.json statt Download (braucht --sha)")
    ap.add_argument("--check", action="store_true", help="nur vergleichen, nichts schreiben")
    a = ap.parse_args()

    if a.input and not a.sha:
        sys.exit("--input braucht --sha, damit die Herkunft im Asset stimmt.")
    sha = a.sha or resolve_sha(a.ref)
    if not SHA_RE.match(sha):
        sys.exit("--sha muss ein voller 40-stelliger Commit-Hash sein.")

    have = current_commit()
    print(f"Asset: {have or '-'}  upstream: {sha}")
    if a.check:
        sys.exit(0 if have == sha else 1)
    if have == sha:
        print("Schon auf diesem Stand, nichts zu tun.")
        return

    text = Path(a.input).read_text(encoding="utf-8") if a.input else download(sha)
    raw = json.loads(text)
    if not isinstance(raw, dict):
        sys.exit("Oberste Ebene ist kein Objekt.")
    doc = compact(raw, sha, datetime.date.today().isoformat())
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print(f"{doc['count']} Eintraege -> {OUT.relative_to(OUT.parents[5])} ({OUT.stat().st_size // 1024} KiB)")


if __name__ == "__main__":
    main()

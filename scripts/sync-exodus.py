#!/usr/bin/env python3
"""
Holt die Exodus-Privacy-Trackerliste (Paket-Praefixe je Tracker) und schreibt sie als kompaktes Asset fuer die
App: app/src/main/assets/trackers/exodus_trackers.json

Quelle: Exodus Privacy ist die urspruengliche Datenbank (https://exodus-privacy.eu.org). Ihre API gibt Apps
keine Schluessel, deshalb kommt die Liste hier aus einer oeffentlichen Kopie: der Datei
`app/src/main/assets/exodus_trackers.json` im Repository pass-with-high-score/universal-installer
(GPL-3.0), gebunden an einen festen Commit. Lizenz der Daten laut Exodus-API-Dokumentation: ODbL 1.0
(Datenbank), DbCL 1.0 (Inhalte) - siehe NOTICE.md. Wer die Daten direkt von Exodus bekommt (ETIP), kann hier
`--url` oder `--input` mit einer Datei im gleichen Format (Liste von Objekten mit name/signature/categories/website)
benutzen.

Die App hat keine Internet-Berechtigung: aktualisiert wird nur hier, beim Entwickeln.

Aufruf:
  scripts/sync-exodus.py                     # aktueller Stand von "main"
  scripts/sync-exodus.py --sha <40 hex>      # exakt dieser Commit
  scripts/sync-exodus.py --input f.json --sha <40 hex> [--repo owner/name]
  scripts/sync-exodus.py --check             # nur pruefen, ob die Quelle neuer ist (Exit 1 = veraltet)

Ausgabe (kompakt): {"source","via","license","commit","fetched","count","trackers":[{"n","s":[Praefixe],"c":[Kategorien],"w"}]}
"""
import argparse
import datetime
import json
import re
import subprocess
import sys
import urllib.request
from pathlib import Path

REPO = "pass-with-high-score/universal-installer"
SRC_PATH = "app/src/main/assets/exodus_trackers.json"
OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/trackers/exodus_trackers.json"

SHA_RE = re.compile(r"^[0-9a-f]{40}$")
# Java-Paket-/Klassenpraefix wie im Dex (mit Punkten); '$' fuer innere Klassen. Ein fuehrender Punkt
# (".tealium.") heisst bei Exodus "irgendwo im Namen" - die App uebersetzt ihn zu "/tealium/".
PREFIX_RE = re.compile(r"^\.?[A-Za-z_][A-Za-z0-9_$]*(\.[A-Za-z_][A-Za-z0-9_$]*)*\.?$")
KNOWN_CATEGORIES = {"Analytics", "Advertisement", "Location", "Profiling", "Identification", "Crash reporting"}
MIN_TRACKERS = 200  # Schutz gegen eine leere oder falsche Antwort


def resolve_sha(repo: str, ref: str) -> str:
    # Annotierte Tags liefern zwei Zeilen: das Tag-Objekt und "<tag>^{}" = der Commit. Der Commit zaehlt.
    lines = subprocess.run(
        ["git", "ls-remote", f"https://github.com/{repo}.git", ref, f"{ref}^{{}}"],
        check=True, capture_output=True, text=True,
    ).stdout.splitlines()
    refs = [l.split("\t") for l in lines if "\t" in l]
    peeled = [sha for sha, name in refs if name.endswith("^{}")]
    sha = peeled[0] if peeled else (refs[0][0] if refs else "")
    if not SHA_RE.match(sha):
        sys.exit(f"Konnte '{ref}' nicht zu einem Commit aufloesen.")
    return sha


def download(repo: str, sha: str) -> str:
    url = f"https://raw.githubusercontent.com/{repo}/{sha}/{SRC_PATH}"
    with urllib.request.urlopen(url, timeout=120) as r:
        return r.read().decode("utf-8")


def compact(raw: list, repo: str, sha: str, today: str) -> dict:
    out, warnings = [], []
    for t in raw:
        if not isinstance(t, dict) or not isinstance(t.get("name"), str) or not t["name"].strip():
            warnings.append(f"Eintrag ohne Namen uebersprungen: {str(t)[:60]!r}")
            continue
        name = t["name"].strip()
        prefixes, seen = [], set()
        for p in str(t.get("signature") or "").split("|"):
            p = p.strip()
            if not p:
                continue
            # Namen mit Sonderzeichen (z. B. Bindestrich) kommen im Dex nie vor
            if not PREFIX_RE.match(p):
                warnings.append(f"{name}: Praefix {p!r} passt nicht auf Dex-Klassennamen, uebersprungen")
                continue
            if p not in seen:
                seen.add(p)
                prefixes.append(p)
        if not prefixes:
            warnings.append(f"{name}: kein brauchbarer Praefix, Eintrag entfaellt")
            continue
        cats = [c for c in (t.get("categories") or []) if isinstance(c, str)]
        for c in cats:
            if c not in KNOWN_CATEGORIES:
                warnings.append(f"{name}: unbekannte Kategorie {c!r} (die App ordnet sie 'Sonstige' zu)")
        item = {"n": name, "s": prefixes}
        if cats:
            item["c"] = cats
        site = t.get("website")
        if isinstance(site, str) and site.startswith(("http://", "https://")):
            item["w"] = site
        out.append(item)
    if len(out) < MIN_TRACKERS:
        sys.exit(f"Nur {len(out)} gueltige Tracker - das sieht nicht nach der Liste aus. Abbruch.")
    for w in warnings[:25]:
        print("Warnung:", w, file=sys.stderr)
    if len(warnings) > 25:
        print(f"... und {len(warnings) - 25} weitere Warnungen", file=sys.stderr)
    out.sort(key=lambda x: x["n"].lower())
    return {
        "source": "Exodus Privacy",
        "via": repo,
        "license": "ODbL-1.0 (database), DbCL-1.0 (contents)",
        "commit": sha,
        "fetched": today,
        "count": len(out),
        "trackers": out,
    }


def current_commit() -> str | None:
    try:
        return json.loads(OUT.read_text(encoding="utf-8")).get("commit")
    except (OSError, ValueError):
        return None


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--repo", default=REPO, help="Quell-Repository owner/name (Standard: universal-installer)")
    ap.add_argument("--ref", default="main")
    ap.add_argument("--sha")
    ap.add_argument("--input", help="lokale Datei statt Download (braucht --sha)")
    ap.add_argument("--check", action="store_true")
    a = ap.parse_args()
    if a.input and not a.sha:
        sys.exit("--input braucht --sha, damit die Herkunft im Asset stimmt.")
    sha = a.sha or resolve_sha(a.repo, a.ref)
    if not SHA_RE.match(sha):
        sys.exit("--sha muss ein voller 40-stelliger Commit-Hash sein.")
    have = current_commit()
    print(f"Asset: {have or '-'}  Quelle: {sha}")
    if a.check:
        sys.exit(0 if have == sha else 1)
    if have == sha:
        print("Schon auf diesem Stand, nichts zu tun.")
        return
    raw = json.loads(Path(a.input).read_text(encoding="utf-8") if a.input else download(a.repo, sha))
    if not isinstance(raw, list):
        sys.exit("Oberste Ebene ist keine Liste.")
    doc = compact(raw, a.repo, sha, datetime.date.today().isoformat())
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print(f"{doc['count']} Tracker -> {OUT.relative_to(OUT.parents[5])} ({OUT.stat().st_size // 1024} KiB)")


if __name__ == "__main__":
    main()

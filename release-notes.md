### English

**App Ops Shizuku 1.24.0** — debloat, tracker lists and APK check.

**Debloat** (Tools → Debloat)

- Disables preinstalled system apps in groups, following the stages of the UAD-ng list (Recommended / Advanced / Expert / Unsafe).
- Only "Recommended" is preselected; every app can be picked separately. "Unsafe" is hidden and needs its own confirmation.
- Templates can be saved and loaded, and there is a restore.
- Apps are only disabled (`pm disable-user`, `disable-until-used` as fallback), never uninstalled. Launcher, keyboard, Shizuku and this app are never offered.
- **Not tested on a device yet.**

**Trackers from the Exodus list** (Network & trackers)

- About 430 trackers, grouped by kind, details on tap.
- New search engine (Aho–Corasick, ~0.5 s for a 63 MB dex), so more apps are scanned in the same time.
- New tool **"Check APK"**: shows trackers, version and sensitive permissions of a `.apk`/`.apks`/`.xapk`/`.apkm` without installing it — also as a share target.
- **Not tested on a device yet.** Tracker hits were tested with synthetic data, not with a Play Store APK.

**Extended tracker search**

- A button, not automatic: it points to foreign packages with tracker words, matching SDK keys, tracker addresses, foreign background components and an inventory of all foreign libraries.
- Calibrated against six tracker-free F-Droid apps and this app's own APK: none flagged there. NewPipe's ACRA and Element's Sentry are found, which is correct.

**Fixes**

- The search button on the network tab no longer stays greyed out.
- An APK without a readable manifest was skipped by the extended search — fixed.
- The share target accepts `content://` only.

**Limits**

- Still no INTERNET permission: the lists ship with the app.
- No functional change to vault, clones, components and network rules.

Updatable over 1.23.3 (versionCode 59).

Download: https://github.com/pikatchu2k3/AppOpsShizuku/releases/latest

### Deutsch

**App Ops Shizuku 1.24.0** — Debloat, Trackerlisten und APK-Prüfung.

**Debloat** (Werkzeuge → Debloat)

- Schaltet vorinstallierte System-Apps gruppenweise ab, nach den Stufen der UAD-ng-Liste (Empfohlen / Fortgeschritten / Experte / Unsicher).
- Vorausgewählt ist nur „Empfohlen“; jede App lässt sich einzeln an- und abwählen. „Unsicher“ ist ausgeblendet und braucht eine eigene Rückfrage.
- Vorlagen lassen sich speichern und laden, „Wiederherstellen“ ist dabei.
- Es wird nur deaktiviert (`pm disable-user`, notfalls `disable-until-used`), nie deinstalliert. Launcher, Tastatur, Shizuku und diese App werden nie angeboten.
- **Noch nicht auf einem Gerät geprüft.**

**Tracker aus der Exodus-Liste** (Netz & Tracker)

- Rund 430 Tracker, nach Art gruppiert, Details per Tipp.
- Neuer Suchautomat (Aho–Corasick, ~0,5 s für 63 MB Dex): in derselben Zeit werden mehr Apps durchsucht.
- Neues Werkzeug **„APK prüfen“**: Tracker, Version und sensible Berechtigungen einer `.apk`/`.apks`/`.xapk`/`.apkm`, ohne Installation — auch als Teilen-Ziel.
- **Noch nicht auf einem Gerät geprüft.** Treffer wurden mit künstlichen Daten getestet, nicht mit einer Play-Store-APK.

**Erweiterte Tracker-Suche**

- Ein Knopf, nicht automatisch: zeigt fremde Pakete mit Tracker-Wörtern, passende SDK-Schlüssel, Tracker-Adressen, fremde Hintergrund-Komponenten und eine Bestandsliste aller fremden Bibliotheken.
- Kalibriert an sechs tracker-freien F-Droid-Apps und der eigenen APK: dort keine Auffälligen. ACRA in NewPipe und Sentry in Element werden gefunden, das ist richtig.

**Behoben**

- Der Suchknopf im Netz-Reiter bleibt nicht mehr ausgegraut.
- Eine APK ohne lesbares Manifest wurde von der erweiterten Suche übersprungen — behoben.
- Das Teilen-Ziel nimmt nur noch `content://` an.

**Grenzen**

- Weiterhin keine INTERNET-Berechtigung: die Listen sind in der App enthalten.
- An Vault, Klonen, Komponenten und Netz-Regeln nichts geändert.

Updatefähig über 1.23.3 (versionCode 59).

Download: https://github.com/pikatchu2k3/AppOpsShizuku/releases/latest

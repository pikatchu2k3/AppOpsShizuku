### English

**App Ops Shizuku 1.24.2** — safety first.

**Restoring can no longer surprise you**

- "Restore" now asks before it starts. The dialog says plainly that the patched app is uninstalled when the signature differs — and that its app data goes with it.
- The signing key is no longer thrown away when it cannot be read. Unreadable files are set aside as `*.unlesbar-<timestamp>` and read a second time, so a short keystore hiccup no longer costs the identity that all patched apps and clones depend on.
- Saved original APKs are swapped in atomically. If the saved set no longer matches the installed app, patching stops with a clear message instead of overwriting the originals with an app that may already be patched.

**Verification you can check**

- The unit tests no longer depend on one machine: `aapt2` and `android.jar` are resolved through `ANDROID_HOME`. Five tests that used to exit silently now run with real assertions.
- 546 tests per edition, 0 failures, 0 skipped. The CI is green for the first time — including lint, the unsigned release build, the "no prebuilt binaries" check and the "location permission only in full" check.

Updatable over 1.24.1 (versionCode 61).

Download: https://github.com/pikatchu2k3/AppOpsShizuku/releases/latest

### Deutsch

**App Ops Shizuku 1.24.2** — Sicherheit vor Bequemlichkeit.

**Wiederherstellen überrascht nicht mehr**

- „Wiederherstellen" fragt jetzt vorher nach. Der Dialog sagt klar, dass die gepatchte App bei abweichender Signatur deinstalliert wird — samt ihrer App-Daten.
- Der Signaturschlüssel wird nicht mehr weggeworfen, wenn er nicht lesbar ist. Unlesbare Dateien werden als `*.unlesbar-<Zeitstempel>` beiseitegelegt und ein zweites Mal gelesen; ein kurzer Aussetzer des Schlüsselspeichers kostet damit nicht mehr die Identität, an der alle gepatchten Apps und Klone hängen.
- Gesicherte Original-APKs werden atomar getauscht. Passt der gesicherte Satz nicht mehr zur installierten App, bricht das Patchen mit klarer Meldung ab, statt die Originale durch eine womöglich schon gepatchte App zu ersetzen.

**Prüfbar statt behauptet**

- Die Tests hängen nicht mehr an einem Rechner: `aapt2` und `android.jar` werden über `ANDROID_HOME` gefunden. Fünf Tests, die vorher still ausgestiegen sind, prüfen jetzt wirklich etwas.
- 546 Tests je Variante, 0 Fehler, 0 übersprungen. Die CI ist zum ersten Mal grün — inklusive Lint, unsigniertem Release-Build, Binärdatei-Prüfung und der Prüfung „Standort nur in full".

Aktualisierbar über 1.24.1 (versionCode 61).

Download: https://github.com/pikatchu2k3/AppOpsShizuku/releases/latest

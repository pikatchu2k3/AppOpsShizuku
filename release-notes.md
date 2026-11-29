### English

**App Ops Shizuku 1.23.2** — vault works from the app detail screen.

**Vault**

- 1.23.1 still did not add the app to the vault when you used the app detail screen (Stealth tab). The patch reported success and the clone started, but the calculator icon stayed hidden and nothing was stored, with no message. The cause: the screen looked for the saved original APK only when it opened. On the first patch of an app that file does not exist yet, so the vault step was skipped. The file is now looked up again once the patch is done.
- Both stealth screens now use the same code to choose the vault target: for a clone, the clone package plus the original class, and only if that activity can actually be started. Otherwise the result dialog says so, nothing is stored, and the calculator icon stays hidden.
- Tested on a Redmi Note 4 (LineageOS 21 / Android 14) through the app detail screen: clone + vault → calculator icon appears, PIN 12345 lists the clone, tapping it opens the clone. Clone without vault → the clone has its own launcher icon and starts.

**Limits**

- Same as 1.23.1: clones made with 1.23.0 or earlier must be uninstalled and cloned again; apps with code in split APKs (dynamic features) cannot be cloned; provider authorities without the package name are not renamed.

Updatable over 1.23.1 (versionCode 57).

Download: https://github.com/pikatchu2k3/AppOpsShizuku/releases/latest

### Deutsch

**App Ops Shizuku 1.23.2** — Vault funktioniert aus der App-Detailansicht.

**Vault**

- In 1.23.1 nahm die App-Detailansicht (Tab Tarnung) die App weiterhin nicht in den Vault auf. Der Patch meldete Erfolg und der Klon startete, aber das Rechner-Icon blieb verborgen und nichts wurde gespeichert, ohne Hinweis. Ursache: Der Bildschirm suchte die gesicherte Original-APK nur beim Öffnen. Beim ersten Patch einer App gibt es diese Datei noch nicht, also fiel der Vault-Schritt aus. Jetzt wird die Datei nach dem Patch erneut gesucht.
- Beide Tarn-Bildschirme bestimmen das Vault-Ziel jetzt mit demselben Code: beim Klon Klon-Paket plus Original-Klasse, und nur, wenn sich diese Activity wirklich starten lässt. Sonst sagt der Ergebnisdialog das, nichts wird gespeichert, das Rechner-Icon bleibt verborgen.
- Getestet auf einem Redmi Note 4 (LineageOS 21 / Android 14) über die App-Detailansicht: Klon + Vault → Rechner-Icon erscheint, PIN 12345 zeigt den Klon, Antippen öffnet ihn. Klon ohne Vault → der Klon hat ein eigenes Launcher-Icon und startet.

**Grenzen**

- Wie in 1.23.1: Klone aus 1.23.0 oder älter deinstallieren und neu klonen; Apps mit Code in Split-APKs (Dynamic Features) lassen sich nicht klonen; Provider-Autoritäten ohne Paketnamen werden nicht umbenannt.

Updatefähig über 1.23.1 (versionCode 57).

Download: https://github.com/pikatchu2k3/AppOpsShizuku/releases/latest

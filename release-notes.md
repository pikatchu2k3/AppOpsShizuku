### English

**App Ops Shizuku 1.23.1** — clones start again.

**Clones**

- A clone ("Install as parallel app") was installed but could not be started: classes were moved into the new package, but layouts, resources and reflection still named them under the old one (`ClassNotFoundException` at start; with split APKs this showed up as "Failed to open dex files … Entry not found").
- Clones now work like `applicationId` vs. `namespace` in Gradle: the classes stay where they are, only the package name, content-provider authorities and the app's own permissions get the new name. The code gets only the matching string constants. Dex files without such strings are no longer rebuilt, so cloning big apps is faster.
- Permissions that end in the package name (`<permission>.<package>`, e.g. Baidu Push) are renamed too; before, the clone failed with `INSTALL_FAILED_DUPLICATE_PERMISSION`.
- Tested on a Redmi Note 4 (LineageOS 21 / Android 14) with a single-APK app and with a split-APK app (base + 2 config splits): both clones install, appear with a launcher entry and stay open.

**Stealth options**

- "Install as parallel app" was on by default, so every app you opened looked as if the switch had carried over, and patching silently created a clone. All stealth options now start off for each app and are not remembered.

**Vault**

- The vault only stores an app if its activity can actually be started. Otherwise the result dialog says so, nothing is stored, and the calculator icon stays hidden. Before, a broken clone could be stored, and tapping it just closed the calculator.
- For a clone the vault now stores the right activity (clone package, original class).
- The calculator also disables its recents screenshot on Android 13+ (in addition to `FLAG_SECURE`).

**Limits**

- Clones made with 1.23.0 or earlier keep their broken code. Uninstall such a clone and clone again.
- Apps with code in split APKs (dynamic features) still cannot be cloned.
- Content-provider authorities that do not contain the package name (some SDKs) are not renamed; such a clone cannot be installed next to the original.

Updatable over 1.23.0 (versionCode 56).

Download: https://github.com/pikatchu2k3/AppOpsShizuku/releases/latest

### Deutsch

**App Ops Shizuku 1.23.1** — Klone starten wieder.

**Klone**

- Ein Klon („Als parallele App installieren“) wurde installiert, ließ sich aber nicht starten: Die Klassen wurden ins neue Paket verschoben, Layouts, Ressourcen und Reflection nannten sie aber weiter unter dem alten Namen (`ClassNotFoundException` beim Start; bei Split-APKs als „Failed to open dex files … Entry not found“ sichtbar).
- Klone funktionieren jetzt wie `applicationId` und `namespace` bei Gradle: Die Klassen bleiben, wo sie sind; nur Paketname, Provider-Autoritäten und eigene Berechtigungen bekommen den neuen Namen. Im Code werden nur die passenden String-Konstanten getauscht. Dex-Dateien ohne solche Strings werden nicht mehr neu gebaut, das Klonen großer Apps geht schneller.
- Berechtigungen, die auf den Paketnamen enden (`<Berechtigung>.<Paket>`, z. B. Baidu Push), werden mit umbenannt; vorher scheiterte der Klon mit `INSTALL_FAILED_DUPLICATE_PERMISSION`.
- Getestet auf einem Redmi Note 4 (LineageOS 21 / Android 14) mit einer Ein-APK-App und einer Split-APK-App (base + 2 Config-Splits): Beide Klone installieren, haben einen Launcher-Eintrag und bleiben offen.

**Tarn-Optionen**

- „Als parallele App installieren“ war standardmäßig an. Bei jeder geöffneten App sah es aus, als wäre der Schalter übernommen worden, und ein Patch legte ungewollt einen Klon an. Alle Tarn-Optionen starten jetzt für jede App aus und werden nicht gemerkt.

**Vault**

- Der Vault nimmt eine App nur auf, wenn sich ihre Activity wirklich starten lässt. Sonst sagt der Ergebnisdialog das, nichts wird gespeichert, das Rechner-Icon bleibt verborgen. Vorher konnte ein kaputter Klon im Vault landen, und Antippen schloss nur den Rechner.
- Bei einem Klon merkt sich der Vault jetzt die richtige Activity (Klon-Paket, Original-Klasse).
- Der Rechner schaltet unter Android 13+ zusätzlich das Vorschaubild in „Zuletzt verwendet“ ab (neben `FLAG_SECURE`).

**Grenzen**

- Klone aus 1.23.0 oder älter behalten ihren kaputten Code. Solchen Klon deinstallieren und neu klonen.
- Apps mit Code in Split-APKs (Dynamic Features) lassen sich weiterhin nicht klonen.
- Provider-Autoritäten, die den Paketnamen nicht enthalten (manche SDKs), werden nicht umbenannt; ein solcher Klon lässt sich nicht neben dem Original installieren.

Updatefähig über 1.23.0 (versionCode 56).

Download: https://github.com/pikatchu2k3/AppOpsShizuku/releases/latest

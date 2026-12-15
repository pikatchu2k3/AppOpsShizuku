### English

**App Ops Shizuku 1.24.6** — reproducible build fix.

- Releases are now signed with a dedicated release key (certificate SHA-256 `f44a2fd8d67be3fe53f87e767e0421c2eb64b84594bcfa1825c90d5ef30f25d5`) instead of the Android debug certificate. This is the signature F-Droid will publish as well (reproducible build).
- **Updating from 1.24.4 or older needs a one-time reinstall** (Android does not allow a signature change): export a backup in the app, uninstall the old version (app data is deleted), install this one, import the backup.
- The APK no longer embeds Git information so F-Droid can rebuild it bit by bit. Same signing key as 1.24.5 (if you already installed 1.24.5, this updates normally).
- No functional changes to the app itself.

### Deutsch

**App Ops Shizuku 1.24.6** — Fix für reproduzierbaren Build.

- Veröffentlichte Versionen sind jetzt mit einem eigenen Release-Schlüssel signiert (Zertifikat-SHA-256 `f44a2fd8d67be3fe53f87e767e0421c2eb64b84594bcfa1825c90d5ef30f25d5`) statt mit dem Android-Debug-Zertifikat. Mit dieser Signatur veröffentlicht auch F-Droid (reproduzierbarer Build).
- **Das Update von 1.24.4 oder älter braucht einmal eine Neuinstallation** (Android erlaubt keinen Signaturwechsel): in der App ein Backup exportieren, die alte Version deinstallieren (App-Daten werden gelöscht), diese installieren, das Backup importieren.
- Die APK enthält keine Git-Informationen mehr, damit F-Droid sie bitgleich nachbauen kann. Gleicher Schlüssel wie 1.24.5 (wer 1.24.5 schon hat, aktualisiert normal).
- Keine funktionalen Änderungen an der App.

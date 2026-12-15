### English

**App Ops Shizuku 1.24.5** — new release signing key.

- Releases are now signed with a dedicated release key (certificate SHA-256 `f44a2fd8d67be3fe53f87e767e0421c2eb64b84594bcfa1825c90d5ef30f25d5`) instead of the Android debug certificate. This is the signature F-Droid will publish as well (reproducible build).
- **Updating from 1.24.4 or older needs a one-time reinstall** (Android does not allow a signature change): export a backup in the app, uninstall the old version (app data is deleted), install this one, import the backup.
- No functional changes to the app itself.

### Deutsch

**App Ops Shizuku 1.24.5** — neuer Release-Schlüssel.

- Veröffentlichte Versionen sind jetzt mit einem eigenen Release-Schlüssel signiert (Zertifikat-SHA-256 `f44a2fd8d67be3fe53f87e767e0421c2eb64b84594bcfa1825c90d5ef30f25d5`) statt mit dem Android-Debug-Zertifikat. Mit dieser Signatur veröffentlicht auch F-Droid (reproduzierbarer Build).
- **Das Update von 1.24.4 oder älter braucht einmal eine Neuinstallation** (Android erlaubt keinen Signaturwechsel): in der App ein Backup exportieren, die alte Version deinstallieren (App-Daten werden gelöscht), diese installieren, das Backup importieren.
- Keine funktionalen Änderungen an der App.

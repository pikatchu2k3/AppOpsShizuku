### English

**App Ops Shizuku 1.23.0** — the calculator vault is built in.

**Calculator vault**

- "Hide as calculator (vault)" no longer needs the separate companion app (`de.minipc.calcyou`). One APK does everything.
- After the first vault patch a **Calculator** icon appears in the launcher. It is a working calculator (+ − × ÷, %, ±, decimal, precedence). Your PIN followed by `=` lists the hidden apps; tap one to open it, long-press to remove it from the list.
- Several hidden apps can live in the vault. The PIN (4–10 digits) applies to the whole vault. A PIN typed into the patch dialog replaces the current one; leaving it empty keeps it (the first patch uses `12345`).
- The PIN is stored only as a salted PBKDF2 hash in app-private storage. The calculator window is `FLAG_SECURE`, so recents show no preview.
- If a hidden app was uninstalled, the vault says so and offers to remove the entry. Removing an entry does not unhide the app; use *Restore* in the Stealth section for that.

**Moving from the external vault**

- Setups made with the old external vault app are not taken over. To get such an app into the built-in vault: *Restore* it, then patch again with the calculator option. The old companion app can then be uninstalled.

**Limits**

- Not tested on a device. The calculator, PIN hashing and vault list were checked by unit tests and the release build only.
- The calculator keeps no history and resets on screen rotation.
- F-Droid builds use F-Droid's signing key; switching between the GitHub and F-Droid build needs a reinstall.

Updatable over 1.22.1 (versionCode 55).

Download: https://github.com/pikatchu2k3/AppOpsShizuku/releases/latest

### Deutsch

**App Ops Shizuku 1.23.0** — der Taschenrechner-Vault ist eingebaut.

**Taschenrechner-Vault**

- „Als Taschenrechner tarnen (Vault)“ braucht die separate Begleit-App (`de.minipc.calcyou`) nicht mehr. Eine APK erledigt alles.
- Nach dem ersten Vault-Patch erscheint im Launcher ein Icon **Rechner**. Er rechnet richtig (+ − × ÷, %, ±, Komma, Punkt vor Strich). Die PIN gefolgt von `=` zeigt die versteckten Apps; antippen öffnet, lange drücken entfernt sie aus der Liste.
- Mehrere versteckte Apps passen in den Vault. Die PIN (4–10 Ziffern) gilt für den ganzen Vault. Eine im Patch-Dialog eingegebene PIN ersetzt die bisherige; bleibt das Feld leer, bleibt sie gleich (beim ersten Patch `12345`).
- Die PIN liegt nur als gesalzener PBKDF2-Hash im privaten App-Speicher. Das Rechnerfenster ist `FLAG_SECURE`, die Verlaufsansicht zeigt also keine Vorschau.
- Wurde eine versteckte App deinstalliert, sagt der Vault das und bietet an, den Eintrag zu entfernen. Entfernen holt die App nicht zurück; dafür gibt es *Wiederherstellen* im Bereich Tarnung.

**Umstieg vom externen Vault**

- Einrichtungen mit der alten externen Vault-App werden nicht übernommen. So kommt eine solche App in den eingebauten Vault: *Wiederherstellen*, dann erneut mit der Rechner-Option patchen. Danach kann die alte Begleit-App deinstalliert werden.

**Grenzen**

- Nicht auf einem Gerät getestet. Rechner, PIN-Hash und Vault-Liste sind nur durch Unit-Tests und den Release-Build geprüft.
- Der Rechner hat keinen Verlauf und beginnt nach dem Drehen des Bildschirms neu.
- F-Droid-Builds nutzen den Schlüssel von F-Droid; ein Wechsel zwischen GitHub- und F-Droid-Build braucht eine Neuinstallation.

Updatefähig über 1.22.1 (versionCode 55).

Download: https://github.com/pikatchu2k3/AppOpsShizuku/releases/latest

# UX-Analyse: Übersichtlichkeit

Stand: 2026-12-10, Branch `claude/kind-cray-8qmbz5`.
Grundlage: Layouts, Fragment- und Activity-Code, deutsche Texte (`values-de/strings.xml`, 943 Einträge) und die Screenshots aus dem Chat.
Die App wurde dafür **nicht** gebaut oder auf einem Gerät ausgeführt (kein Android SDK in dieser Umgebung).

## 0. Umsetzungsstand (2026-12-10)

Umgesetzt in den Commits „Uebersicht Paket A/B/C“ und „Restpunkte“ auf diesem Branch. Geprüft mit Unit-Tests,
Lint und Build beider Varianten sowie Robolectric-Screenshots; **nicht** auf einem echten Gerät mit Shizuku.

| Punkt | Stand |
|---|---|
| 2.1 Dauertexte hinter (i) | umgesetzt für Verhalten, Tarnung, Netz, System, Diagnose, Arbeitsprofil; Einleitungen unter der Titelleiste (Aktivität, Automatik-Regeln, Diagnose) beim ersten Öffnen sichtbar, danach hinter (i) in der Titelleiste. Texte selbst **nicht** gekürzt |
| 2.2 Tracker-Hinweis dreimal | umgesetzt (ein Kasten mit Knopf „Zum Patch“) |
| 2.3 Gefahren-Optik | umgesetzt (Bereich „App-Zustand“, roter Rand) |
| 2.4 Einheitliche Bedienelemente | MaterialSwitch überall; Abschnittsköpfe als Stil; Standby-Stufe als Segmente, die den gelesenen Wert markieren. Radio-Listen mit langen Texten bleiben |
| 2.5 Doppelte Symbole | umgesetzt (eigenes Diagnose-Symbol, Verlauf nur im Kopf) |
| 3.1 Apps | Filter-Chips mit Zählern; Hinweis-Kästen gebündelt („+N weitere“); keine „unverändert“-Zeile |
| 3.2 Werkzeuge | drei Gruppen, Bezugsquellen unter Einstellungen |
| 3.3 Einstellungen | gegliedert |
| 3.4 Reiter | kurze Namen; Punkt am Reiter bei Verhalten (eigene Eingriffe), Tarnung (gepatcht), Netz (Sperre aktiv) |
| 3.5 Rechte | nicht angeforderte Rechte eingeklappt, Statistik als Filter, ein Sammel-Knopf |
| 3.6 Verhalten | drei Segmente, Zustandszeile, Einzelregler eingeklappt, Bildschirm-Aus ausgeblendet solange „Nur bei Bedarf“ greift; Komponenten als eigener Bildschirm mit Suche |
| 3.7 Tarnung | einklappbare Bereiche mit Kurzstand, feste Aktionsleiste, Beta-Hinweis nach „Verstanden“ einzeilig |
| 3.8 Netz | Zusammenfassung, Text-Knopf zum Zurücksetzen, Tracker nach Art mit Zahl im Kopf |
| 3.9 Aktivität | „N weitere zeigen“, Systemapps ausblendbar. Sensortyp: nicht umgesetzt (liefert der Parser nicht) |
| 3.10 Debloat | Stufen farblich getrennt (Streifen + Titel); feste Leiste gab es schon |
| 4 Alte ComponentsActivity | durch den neuen Komponenten-Bildschirm ersetzt |
| **13 Standby/Akku/Profil zusammenlegen** | **bewusst nicht umgesetzt**: ändert die Bedienlogik und muss an echten Apps erprobt werden. Stattdessen Profil oben, Einzelregler eingeklappt |

---

## 1. Kurzfazit

Die App kann sehr viel, zeigt aber fast alles **gleichzeitig und gleich laut** an. Die Funktionen sind nicht das Problem, aber die Gewichtung fehlt. Es gibt vier Hauptursachen:

1. **Zu viel Dauertext.** Erklärungen stehen fest im Bild, statt hinter dem vorhandenen (i)-Mechanismus.
2. **Lange Einzelseiten.** „Verhalten“ (10 Karten) und „Tarnung“ (6 Unterbereiche in einer Karte) sind Scroll-Marathons.
3. **Unwichtiges ist so sichtbar wie Wichtiges.** Beispiele: nicht angeforderte Berechtigungen in voller Größe, zehn gleich große Werkzeug-Karten.
4. **Kleine Doppelungen und Inkonsistenzen,** etwa dasselbe Icon für zwei Funktionen, derselbe Hinweis dreimal oder alte und neue Schalter-Typen gemischt.

**Die fünf wirksamsten Maßnahmen:**

| # | Maßnahme | Wirkung | Aufwand |
|---|---|---|---|
| 1 | Nicht angeforderte Berechtigungen in eine eingeklappte Gruppe am Listenende | sehr hoch | S |
| 2 | „Verhalten“ mit Segment-Buttons in 3–4 Bereiche teilen, Komponentenliste als eigener Bildschirm | sehr hoch | M |
| 3 | „Tarnung“: Zusammenfassung + eingeklappte Unterbereiche + feste „Anwenden“-Leiste unten | hoch | M |
| 4 | Dauertexte auf das (i)-System umstellen; den „Kann nicht blockieren“-Hinweis nur einmal zeigen | hoch | S |
| 5 | Werkzeuge in 3 Gruppen ordnen; Bezugsquellen in „Einstellungen → Über“ verschieben | mittel | S |

---

## 2. Querschnittsthemen (ganze App)

### 2.1 Textdichte

- `fragment_behavior.xml` hat **20 Fließtexte**, davon sind nur 9 als einklappbarer Hinweis (`tag="hint"`) markiert. `fragment_stealth.xml` hat 11, davon 7 als Hinweis.
- Typische Längen: `strip_description` 418 Zeichen, `stealth_beta_notice` 413, `behavior_standby_text` 400, `screen_off_text` 399, `ondemand_text` 381, `lifecycle_text` 362.
- Der Mechanismus `ui/Hints.kt` (Text hinter einem (i)-Knopf) existiert schon, wird aber nur in 3 Fragmenten verwendet. In keiner Activity (System, Debloat, APK-Prüfung, Diagnose, Arbeitsprofil, Aktivität) kommt er zum Einsatz.

**Empfehlung**
- Regel: **Dauerhaft sichtbar ist nur, was den aktuellen Zustand beschreibt oder vor Datenverlust warnt.** Alles Erklärende kommt hinter (i).
- `Hints.install(...)` auch in den Activities aufrufen und die Erklärtexte dort mit `android:tag="hint"` versehen. Das betrifft `activity_intro`, `dns_hint`, `power_intro`, `rules_intro`, `workprofile_hint`, `diag_intro`, `errlog_intro` und `discover_hint`.
- Lange Texte auf **eine Kernaussage pro Satz** kürzen. Details (Android-Versionen, Bucket-Tabellen) gehören in den aufgeklappten Teil.

### 2.2 Dieselbe Botschaft mehrfach

Im Reiter „Netz & Tracker“ steht dreimal sinngemäß „Hier lässt sich Tracker-Code nicht abschalten, das geht nur per Patch im Reiter Tarnung“:
- `net_honesty` (farbiger Kasten oben),
- `net_tracker_not_blockable` (Absatz unter „Was steckt in der App?“, im Screenshot gut sichtbar),
- teilweise auch `net_diag_hint`.

**Empfehlung:** Den Kasten oben behalten und um einen Knopf „Zum Patch (Tarnung)“ ergänzen, der direkt den Reiter wechselt. `net_tracker_not_blockable` ganz streichen oder als (i)-Hinweis anlegen.

### 2.3 Gefährliches vs. Harmloses

- In „Verhalten“ stehen **„App deaktivieren“, „Einfrieren“ und „Daten löschen“ ganz oben**, also vor den alltäglichen Einstellungen wie Standby und Akku. Wer die Seite nur öffnet, sieht zuerst die riskantesten Aktionen.
- „Daten löschen“ ist nicht umkehrbar und hat dieselbe Kartenoptik wie „App optimieren“.

**Empfehlung:** Riskante Aktionen in einen eigenen Bereich **„App-Zustand“** am Ende verschieben. Dazu eine einheitliche Gefahren-Optik: Rahmen in `colorError`, Knopf als `OutlinedButton` in Fehlerfarbe und immer ein Bestätigungsdialog. Eine Variante davon gab es schon in der alten Komponenten-Ansicht (roter Kasten, siehe `stealth_section.png`). Gefährliche Aktionen sollten darin aber nicht farbig vollflächig erscheinen, sondern nur umrandet, sonst wirken sie wie die Hauptaktion.

### 2.4 Uneinheitliche Bedienelemente

- **Schalter:** `fragment_behavior`, `fragment_stealth` und die alte `activity_components` nutzen noch `SwitchMaterial` (Material 2). Die Einstellungen nutzen `MaterialSwitch` (Material 3). Die beiden sehen unterschiedlich aus (Daumen-Größe, Spur, Haken).
- **Abschnittsüberschriften:** Mal `item_category_header` (LabelLarge, Primärfarbe, 16dp Einzug), mal ein Code-TextView in TitleSmall (Aktivität), mal TitleMedium (Netz). Dadurch hat jede Seite eine eigene Hierarchie.
- **Auswahl aus 3–4 Optionen:** In „Verhalten“ gibt es nebeneinander lose Buttons (Standby-Stufe), eine `MaterialButtonToggleGroup` (Profil-Stufe) und senkrechte `RadioGroup`s (Bei Bedarf, Bildschirm aus).

**Empfehlung**
- Überall `MaterialSwitch` verwenden (Suchen & Ersetzen, 3 Layouts).
- **Ein** Überschriften-Stil für Abschnitte (`item_category_header`) und **einer** für Seitentitel in Karten (TitleMedium). Am besten als `style` in `styles_design.xml` festhalten.
- Für 2–4 kurze Optionen immer Segment-Buttons verwenden, wie bei Hell/Dunkel und jetzt auch bei Aktivität. Radio-Listen nur bei langen Optionstexten.

### 2.5 Mehrfach belegte Symbole

- `ic_tune` steht oben im Kopf für **Filter & Sortieren** und in den Werkzeugen für **Diagnose**.
- `ic_history` steht im Kopf **und** als Werkzeug „Änderungsprotokoll“. Dasselbe Ziel ist also über zwei Wege erreichbar.

**Empfehlung:** Für Diagnose ein eigenes Icon verwenden (z. B. Stethoskop oder Käfer). Das Änderungsprotokoll entweder im Kopf **oder** in den Werkzeugen anbieten. Ich empfehle den Kopf, weil man es oft nach einer Änderung braucht.

---

## 3. Bildschirm für Bildschirm

### 3.1 Hauptbildschirm – Apps

**Ist:** Kopf mit Titel und drei runden Knöpfen (Verlauf, Filter/Sortieren, Suche). Darunter können je nach Lage ein Shizuku-Hinweis, ein Backup-Status und eine Abweichungs-Karte („Drift“) erscheinen. Dann folgt die App-Liste, deren Zeilen „3 blockiert · Offline“ bzw. „unverändert“ zeigen.

**Befunde**
- Der Filter („Alle / Blockiert / Geändert“) ist im Popup-Menü des Filter-Knopfs versteckt, zusammen mit Sortierung, Aktualisieren und „Alle Apps zeigen“. Welche Filter es gibt, sieht man erst nach dem Antippen.
- Bis zu drei Hinweis-Kästen (Shizuku, Backup, Drift) können sich über der Liste stapeln und die Liste nach unten drücken.
- „unverändert“ steht bei den meisten Apps und ist damit reines Rauschen.

**Empfehlung**
- **Filter-Chips** (Alle · Blockiert · Geändert) als waagrechte Zeile direkt über der Liste. Das Popup behält nur Sortierung, „Alle Apps zeigen“ und „Aktualisieren“. Aktualisieren alternativ per Pull-to-Refresh.
- Die Zahl je Chip anzeigen („Geändert 12“). So hat man sofort einen Überblick, ohne dass ein Dashboard nötig wird.
- Hinweis-Kästen zu **einem** Banner zusammenfassen, der den wichtigsten Hinweis zeigt und „+1 weiterer“ anbietet.
- Bei unveränderten Apps die Badge-Zeile leer lassen oder den Paketnamen zeigen. Nur Abweichungen hervorheben, gerne mit kleinen farbigen Punkten (rot = blockiert, blau = geändert).

### 3.2 Hauptbildschirm – Werkzeuge

**Ist:** 10 gleich große Verlaufs-Karten untereinander, danach eine Überschrift „Bezugsquellen“ mit 4 weiteren Karten (Obtainium, F-Droid, GitHub, GitLab).

**Befunde**
- 14 gleich gewichtete Karten machen keinen Unterschied zwischen Alltagswerkzeugen (Nach Berechtigung, Netzverbrauch) und seltenen Werkzeugen (Arbeitsprofil, Diagnose).
- Bezugsquellen sind keine Werkzeuge. Sie gehören zu „Über die App“.

**Empfehlung:** Drei Gruppen mit Überschrift:
- **Analysieren:** Nach Berechtigung, Netzverbrauch, Aktivität, APK prüfen
- **Steuern:** Automatik-Regeln, System (Lockdown/DNS/Energie), Debloat, Arbeitsprofil
- **Hilfe & Verlauf:** Änderungsprotokoll (falls nicht im Kopf), Diagnose

Analysieren könnte als 2-Spalten-Raster mit kleineren Kacheln erscheinen, die übrigen als kompakte Liste. Die Bezugsquellen ziehen nach „Einstellungen → Über“.

### 3.3 Hauptbildschirm – Einstellungen

**Ist:** Status-Karte, Quarantäne, Darstellung (Hell/Dunkel, dynamische Farben, Sternanimation), Sicherung, Daueranzeige, Geräteinhaber, Über.

**Befunde:** Inhaltlich in Ordnung, aber ohne erkennbare Gruppierung. Quarantäne (eine Schutzfunktion) steht zwischen Status und Darstellung.

**Empfehlung:** Abschnittsüberschriften **Verbindung · Schutz · Darstellung · Sicherung · Erweitert · Über**. „Geräteinhaber“ und „Daueranzeige“ unter „Erweitert“ einordnen, gern eingeklappt.

### 3.4 App-Details – Kopf und Reiter

**Ist:** Vier Reiter (Berechtigungen · Verhalten · Tarnung · Netz & Tracker). Bei 360dp Breite passen sie nicht nebeneinander, deshalb ist „Netz & Tracker“ im Screenshot angeschnitten.

**Empfehlung**
- Kürzere Reiternamen: **Rechte · Verhalten · Tarnung · Netz**. Dann passen alle vier in den festen Modus (`tabMode="fixed"`).
- Einen kleinen Zähler oder Punkt am Reiter zeigen, wenn dort etwas aktiv ist, z. B. „Tarnung •“ bei gepatchter App oder „Netz •“ bei blockiertem Netz. So sieht man den Zustand, ohne alle Reiter abzulaufen.

### 3.5 Reiter „Berechtigungen“

**Ist:** Kopf-Karte mit Statistik (blockiert / erlaubt / Standard), optional Quarantäne- und Vorschlags-Karte, drei Sammel-Knöpfe (Alle wiederherstellen, Alle blockieren, Vorlage), dann die Liste nach 9 Kategorien.

**Befunde**
- **Nicht angeforderte Berechtigungen** erscheinen als normale Zeile mit Dropdown, wie im Screenshot bei „Kamera · nicht angefordert“ und „Mikrofon · nicht angefordert“. Eine Auswahl bewirkt dort nichts (`onModeSelected` bricht mit einem Toast ab). Bei typischen Apps ist das ein großer Teil der Liste.
- Ebenso „nicht setzbar“ (Gerät kennt die Berechtigung nicht): voll ausgestattete Zeile ohne Funktion.
- Drei gleichrangige Sammel-Knöpfe vor der Liste kosten viel Höhe, und die riskanten Varianten (alles blockieren) stehen gleichwertig daneben.

**Empfehlung**
- Nicht angeforderte und nicht setzbare Einträge **aus den Kategorien herausnehmen** und am Ende in eine eingeklappte Gruppe „Nicht angefordert (14)“ legen. Dort ohne Dropdown, nur als graue Zeile. Das ist der größte Einzelgewinn dieser Analyse.
- Kategorien einklappbar machen. Kategorien mit Abweichungen sind standardmäßig offen, rein „Standard“-Kategorien sind zu.
- Sammel-Knöpfe in **einen** „Alle …“-Knopf mit Menü zusammenlegen (Wiederherstellen · Blockieren · Vorlage anwenden).
- Die Statistik im Kopf antippbar machen: Ein Tipp auf „3 blockiert“ filtert die Liste auf diese 3.

### 3.6 Reiter „Verhalten“

**Ist:** Eine Scroll-Seite mit 10 Karten in dieser Reihenfolge: App deaktivieren, Einfrieren, Daten löschen, Shizuku-Hinweis, Standby-Stufe, Akku-Ausnahme, App optimieren (AOT), Profil „Zuverlässig im Hintergrund“, Nur bei Bedarf, Bei Bildschirm-Aus anhalten, **Komponentenliste**.

**Befunde**
- **Länge:** Das ist die längste Seite der App, rund 20 Texte, 3 Radio-Gruppen und 4 Checkboxen.
- **Doppelung:** Das Profil „Zuverlässig im Hintergrund“ stellt laut eigenem Text *„die Karten oben – Standby-Stufe und Akku-Ausnahme“* ein. Dieselben Einstellungen sind also an zwei Stellen bedienbar, mit dem Zusatzhinweis, dass sich eine gegenseitig überschreibt (`lifecycle_battery_hint`).
- **Gegensätze nebeneinander:** „Nur bei Bedarf“ und „Bei Bildschirm-Aus anhalten“ sind beide Einschränkungs-Modi. Ihr Verhältnis zu „Zuverlässig im Hintergrund“ (das Gegenteil) wird nur über Fließtext erklärt („Das Gegenteil des Profils oben …“).
- **Komponentenliste inline:** Ein `RecyclerView` mit `wrap_content` in einer `ScrollView` recycelt nicht. Bei Apps mit Hunderten Komponenten wird alles auf einmal gebaut, und die Seite wird extrem lang.

**Empfehlung:** Oben die gleichen Segment-Buttons wie bei Aktivität:

```
┌────────────┬────────────┬────────────┬────────────┐
│ Hintergrund│  Automatik │ App-Zustand│ Komponenten│
└────────────┴────────────┴────────────┴────────────┘
```

- **Hintergrund:** eine Auswahl „Hintergrund-Verhalten“ mit drei Stufen statt Standby + Akku + Profil getrennt:
  *Zuverlässig* (Profil) · *Normal* (Systemstandard) · *Eingeschränkt* (Standby „Selten/Eingeschränkt“). Darunter „Details anpassen“, aufklappbar mit den heutigen Einzelreglern für Fortgeschrittene. AOT-Optimierung als kleiner Knopf am Ende.
- **Automatik:** „Nur bei Bedarf“ und „Bei Bildschirm-Aus anhalten“ als **eine** Auswahl, weil sie sich gegenseitig ausschließen sollten: *Aus · Nur bei Bedarf · Bei Bildschirm-Aus anhalten*. Die Unteroptionen erscheinen nur für den gewählten Modus.
- **App-Zustand:** Deaktivieren (mit „Lässt sich nicht deaktivieren? Andere Wege …“), Einfrieren, Daten löschen, in Gefahren-Optik (siehe 2.3).
- **Komponenten:** eigener Vollbild-Bildschirm mit echtem Recycling, Suche und Typ-Filter (Activities / Dienste / Empfänger / Provider).

Oben über den Segmenten eine **Zustandszeile**, z. B. *„Standby: Selten · Akku-Ausnahme: nein · Nur bei Bedarf: aktiv“*. Dann ist ohne Scrollen klar, was gerade gilt.

### 3.7 Reiter „Tarnung“

**Ist:** Beta-Hinweis (413 Zeichen), dann **eine** große Karte mit Verlauf/Icon/Snapshot/VPN/Tresor, Klon, Tracker-Gruppen, Berechtigungen entfernen, Geräte-Spoofing (mit 3 Textfeldern). Ganz am Ende stehen „Anwenden“ und „Wiederherstellen“.

**Befunde**
- Wer oben etwas anhakt, muss für „Anwenden“ bis ganz nach unten scrollen. Was insgesamt ausgewählt ist, sieht man nirgends auf einen Blick.
- Der Beta-Hinweis ist berechtigt, nimmt aber bei jedem Öffnen den halben Bildschirm ein.
- Fünf fachlich verschiedene Themen stehen ohne visuelle Trennung in einer Karte.

**Empfehlung**
- **Feste Aktionsleiste unten:** „3 Änderungen ausgewählt · [Anwenden]“. Sie wird nur sichtbar, wenn sich etwas vom installierten Stand unterscheidet. „Wiederherstellen“ steht als zweiter Knopf darin, sobald die App gepatcht ist.
- **Akkordeon:** fünf eingeklappte Abschnitte (Verbergen · Klon · Tracker · Berechtigungen entfernen · Geräte-Identität). Jeder Kopf zeigt eine Kurz-Zusammenfassung, z. B. „Tracker: Werbung, Analyse“ oder „Identität: aus“.
- Den Beta-Hinweis beim ersten Öffnen voll zeigen und danach auf eine Zeile verkürzen („Beta – vor dem Patchen Daten sichern. Mehr…“). Die Signatur-Folgen (keine Play-Updates) zusätzlich im Bestätigungsdialog von „Anwenden“ nennen. Dort sind sie im entscheidenden Moment sichtbar.

### 3.8 Reiter „Netz & Tracker“

**Ist:** Kasten „Ehrlichkeit“, drei Netz-Schalter, Zurücksetzen, „Was steckt in der App?“ mit langem Absatz, Trackerliste, erweiterte Suche (jetzt mit Ergebnis-Karte und Auto-Scroll).

**Befunde:** Die Dreifach-Botschaft (siehe 2.2). „Alles zurücksetzen“ ist ein großer Outline-Knopf in voller Breite und gleich gewichtet wie die eigentliche Funktion.

**Empfehlung**
- Den Zustand der Schalter oben als Zusammenfassung zeigen („Netz: WLAN erlaubt, Mobil gesperrt“).
- „Alles zurücksetzen“ als Text-Knopf rechtsbündig unter die Schalter setzen.
- Die Trackerliste nach Kategorie gruppieren (Werbung, Analyse, Absturzberichte …), mit einer Zahl im Kopf statt „Gefundene bekannte Tracker: 1“ als eigener Zeile.

### 3.9 Aktivität

Schon umgesetzt: Segment-Buttons statt Stapel. Offen:
- Die Liste wird still auf **50 Einträge** gekürzt (`take(50)`). Am Ende fehlt ein Hinweis „und 23 weitere“ oder ein „Alle zeigen“-Knopf.
- „Sensorzugriff“ zeigt nur „Hat Sensoren abgefragt“ ohne Sensornamen. Den Sensortyp zu zeigen wäre informativer, falls der Parser ihn liefert.
- Systemkomponenten (System-UI, Untersystemdienst, Akku) stehen ganz oben, lassen sich aber kaum sinnvoll einschränken. Ein Schalter „Systemapps ausblenden“ oder eine Trennung „Apps / System“ würde die Liste verkürzen.

### 3.10 Weitere Werkzeuge (kurz)

- **System (Lockdown, DNS, Energie):** 3 Karten mit je eigenem Hinweistext. Die Hinweise auf (i) umstellen. Den DNS-Hinweis („dns_hint“) unter das Eingabefeld als `helperText` des TextInputLayout legen.
- **Debloat:** Eine lange Liste. Prüfen, ob die Kopfzeilen (`item_debloat_header`) die Empfehlungsstufen (sicher / mit Vorsicht / Experte) farblich klar trennen. Sammel-Bestätigung als feste Leiste unten wie bei Tarnung.
- **Diagnose:** Zwei Bereiche (Diagnose, Fehlerprotokoll) mit 5 Knöpfen. „Teilen / Speichern / Leeren“ für das Fehlerprotokoll in ein Überlaufmenü legen.

---

## 4. Technische Altlast mit UX-Bezug

- `ComponentsActivity.kt` (993 Zeilen, `activity_components.xml`) ist im Manifest eingetragen, wird aber **nirgends mehr gestartet**. Sie dupliziert Verhalten und Tarnung (alte Optik wie in `stealth_section.png`). Ich empfehle, sie zu entfernen. Weniger toter Code heißt weniger Gefahr, dass alte Texte oder Muster wieder auftauchen.
- `SwitchMaterial` → `MaterialSwitch` (siehe 2.4).

---

## 5. Vorgeschlagene Reihenfolge

**Paket A – schnelle Gewinne (je unter 1 Std.)**
1. Nicht angeforderte und nicht setzbare Berechtigungen in eine eingeklappte Endgruppe (3.5)
2. Doppelten Tracker-Hinweis streichen, Knopf „Zum Patch“ (2.2 / 3.8)
3. Diagnose-Icon tauschen, Verlauf nur noch an einer Stelle (2.5)
4. `SwitchMaterial` → `MaterialSwitch` (2.4)
5. Aktivität: Hinweis „und N weitere“ (3.9)
6. Reiternamen kürzen, `tabMode="fixed"` (3.4)

**Paket B – Struktur (je etwa ein halber Tag)**
7. Werkzeuge gruppieren, Bezugsquellen nach „Über“ (3.2)
8. Filter-Chips mit Zählern im Hauptbildschirm (3.1)
9. Einstellungen gruppieren (3.3)
10. Dauertexte auf das (i)-System umstellen, App-weit (2.1)

**Paket C – Umbau (je etwa ein Tag)**
11. „Verhalten“ mit Segmenten, Komponenten als eigener Bildschirm (3.6)
12. „Tarnung“ als Akkordeon mit fester Aktionsleiste (3.7)
13. Zusammenlegen von Standby/Akku/Profil zu „Hintergrund-Verhalten“ (3.6). Das ändert die Bedienlogik und sollte vorher an echten Apps erprobt werden.

Paket C ändert Bedienabläufe. Dafür lohnen sich vorher kurze Skizzen (Screenshots oder Mockups) zur Abstimmung.

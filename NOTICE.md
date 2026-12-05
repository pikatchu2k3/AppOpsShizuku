# Third-party data / Fremddaten

This project (GPL-3.0, see [LICENSE](LICENSE)) ships two data sets as app assets. The app has no internet
permission; the data is only refreshed by the scripts below, during development, at a pinned commit.

Dieses Projekt (GPL-3.0, siehe [LICENSE](LICENSE)) liefert zwei Datensätze als App-Assets mit. Die App hat keine
Internet-Berechtigung; die Daten werden nur beim Entwickeln mit den Skripten unten auf einen festen Commit
aktualisiert.

## Debloat list / Debloat-Liste

- File: `app/src/main/assets/debloat/uad_lists.json` — script: `scripts/sync-uad.py`
- Source: [UAD-ng](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation)
  (Universal Debloater Alliance), **GPL-3.0**
- Commit used: recorded in the file (`commit`), currently `61fda8ba7b07aff0fb1351e705455ae3961fb868`
- Changes: condensed to the fields the app needs (package, level, origin, description, dependencies).

## Tracker list / Trackerliste

- File: `app/src/main/assets/trackers/exodus_trackers.json` — script: `scripts/sync-exodus.py`
- Original source: the tracker database of [Exodus Privacy](https://exodus-privacy.eu.org)
  (name, category, code signature, website per tracker). According to Exodus' API documentation the database is
  published under the **Open Database License (ODbL) 1.0** and its contents under the
  **Database Contents License (DbCL) 1.0**.
- Copy used: the file `app/src/main/assets/exodus_trackers.json` of
  [pass-with-high-score/universal-installer](https://github.com/pass-with-high-score/universal-installer)
  (GPL-3.0), commit `df3318f56dc718834ce9269910427fee52d7c722`. The commit, the fetch date and the licenses are
  recorded in the asset file itself.
- Changes: condensed to name, code signatures (as package prefixes), categories and website; entries whose
  signature cannot occur in a Java class name are dropped; the app translates the signatures to the class paths
  stored in a dex file and merges entries that describe the same SDK as an entry of its own small catalog
  (`TrackerDatabase.ALIASES`).
- Attribution: the data comes from Exodus Privacy; the rights in it belong to Exodus Privacy and its
  contributors. The derived asset is published in this public repository, in a documented form, together with
  the script that creates it.
- Exodus does not hand out its API keys to apps; this project does not use the API: it uses a public copy at a
  pinned commit and has no network access at runtime. `scripts/sync-exodus.py --input <file> --sha <40 hex>`
  reads a file in the same format (a list of objects with `name`, `signature`, `categories`, `website`), for
  example an export obtained directly from Exodus.

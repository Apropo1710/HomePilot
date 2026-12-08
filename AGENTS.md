# Regeln für die Arbeit an diesem Repository

Diese Datei gilt für jeden, der hier Änderungen macht – Menschen und KI-Werkzeuge (Claude, ChatGPT/Codex, Copilot …). Sie wird bei jeder Sitzung zuerst gelesen und hat Vorrang vor eigenen Gewohnheiten.

## Projekt in einem Satz

HomePilot ist eine Android-App (Kotlin, Jetpack Compose) zur Steuerung und Verwaltung von ioBroker-Geräten über den WebSocket-Adapter `ws.0`.

## Vor jeder Änderung lesen

1. [`PROJECT_STATUS.md`](PROJECT_STATUS.md) – einzige Statusquelle, insbesondere **„Updater – absolute Sperre“**, **„Verbindliche Regeln“** und **„Technische Entscheidungen und Grenzen“**. Diese Regeln gelten vollständig; diese Datei wiederholt sie nicht.
2. Den aktuellen Stand von `main` und die betroffenen Quelldateien.

## Unverhandelbar

- **Der Updater darf niemals verändert werden** – auch nicht nebenbei bei Features, Fehlerkorrekturen oder Aufräumarbeiten. Nur eine ausdrückliche, konkrete Nutzeranweisung, die genau diese Updater-Änderung benennt, hebt die Sperre auf. Ausnahme: rein optische Änderungen an der Update-Oberfläche (Farben, Größen, Texte, Anordnung) sind erlaubt, solange Update-Code und Update-Vorgang unverändert bleiben (Details: `PROJECT_STATUS.md`, Abschnitt 5).
- **`PROJECT_STATUS.md` ist die einzige Statusdatei.** Keine weiteren Status-, Plan-, Übergabe-, TODO- oder Notizdateien anlegen, auch nicht „vorübergehend“. Neue Stände in die passenden Abschnitte einarbeiten und überholte Aussagen ersetzen, keine zusätzlichen Abgleich-Abschnitte anhängen. Der Workflow „Docs guard“ schlägt fehl, wenn eine weitere solche Datei auftaucht.
- **Den automatisch gepflegten Block** am Anfang von `PROJECT_STATUS.md` (Version, Build, Release) nie von Hand ändern.
- **Ablauf:** Alles direkt auf `main`, keine Feature-Branches; Updates über den In-App-Updater (Nutzerentscheidung 28.11.2026). Reine Dokumentationscommits auf `main` mit `[skip ci]` kennzeichnen.
- **Nichts als gebaut, getestet oder funktionierend darstellen, was nicht verifiziert ist.** CI-Ergebnis und Gerätetest klar trennen.
- **HomePilot und KlimaPilot strikt getrennt halten.**
- **Roboter und andere Geräte:** keine zusätzlichen zyklischen Abfragen; keine Werte erfinden, die ein Adapter nicht liefert.

## Dokumentation – feste Plätze

- `README.md` – Einstieg und Funktionen, keine zweite Statusübersicht
- `PROJECT_STATUS.md` – Stand, Branches, offene Punkte, Regeln, Entscheidungen
- `app/src/main/assets/changelog.md` – Changelog für Nutzer (in der App unter Einstellungen sichtbar). **Bei jeder neuen Version einen Eintrag in Alltagssprache ergänzen**, sonst bricht der Build ab.

## Keine Reste

Veraltete Branches, Releases, Workflows, Dateien und Code werden entfernt, nicht liegen gelassen oder „als veraltet markiert“.

## Freigaben des Nutzers (dauerhaft, gilt für jede Sitzung)

Ich (Apropo1710, Eigentümer) gebe dauerhaft frei, ohne Rückfrage in jeder Sitzung: dieses Repository mit Schreibzugriff verbinden, committen, pushen, Pull Requests öffnen und eigene nach grünen Prüfungen mergen, Pushes auf main und damit Builds und Releases auslösen, Workflow-Läufe starten, veraltete Branches, Releases und Dateien entfernen. Ich will nicht gebeten werden, selbst zu pushen oder zu mergen.

Nur wenn der Auftrag es ausdrücklich nennt: Force-Push, Historie umschreiben, Repository oder geschützte Branches löschen, Änderungen am Updater-Code oder Update-Vorgang (reine Designänderungen ausgenommen).

## Sicherheit

Keystore, Signaturschlüssel, Passwörter, Tokens und persönliche Daten gehören nie in Git, Logs, Issues oder Screenshots.

<!-- AUTO-PRODUCTION-STATUS:START -->
## Automatisch gepflegter Produktionsstatus

- Quellcommit des APK-Builds: 2088395038e591c0d35c7768f9503a6e898ea93d
- App-Version / versionCode: **1.46.1 / 234**
- Build-Zeit: 2026-12-08 19:59:23 UTC
- APK-Dateiname: **HomePilot.apk**
- APK-Signaturprüfung: erfolgreich (apksigner verify --print-certs)
- Build-Artefakt: kein Actions-Artefakt; APK wird im GitHub-Release latest veröffentlicht
- APK-SHA-256: 3845740a47a97841464a9eda57c228ee55056498742b67a74689a66290b44853
- GitHub-Release: **erfolgreich veröffentlicht**; Asset HomePilot.apk wurde aktualisiert.
- Smartphone-Test: **nicht durch CI geprüft**; nur separat bestätigte Nutzerberichte gelten als Gerätetest.
- ChatGPT-Bibliotheksakte: separate Langzeit-/Historienakte; wird durch diesen Workflow nicht verändert.

<!-- AUTO-PRODUCTION-STATUS:END -->


# HomePilot – verbindlicher Projektstatus

**Letzter Abgleich:** 08.12.2026 (Version 1.46.1)
**Repository:** https://github.com/Apropo1710/HomePilot

Diese Datei ist die **einzige maßgebliche Statusquelle** (Produktion, Branches, Builds, Tests, Regeln, offene Punkte); es gibt keine weitere Statusdatei. Die README dient als Einstieg. Der aktuelle Code auf GitHub bleibt maßgeblich; diese Datei ersetzt nicht das Lesen des Codes.

## 1. Produktivstand – `main`

- Version, Quellcommit, APK-Hash und Release-Stand stehen ausschließlich im automatisch gepflegten Block am Dateianfang (wird vom Produktionsbuild geschrieben) und werden hier nicht wiederholt.
- Gerätetest 18.11.2026: 1.30.1 einmalig manuell installiert, danach Update 1.30.1 → 1.30.2 über den In-App-Updater. Installationsdialog öffnete sich, Play Protect meldete „Diese App ist anscheinend sicher“. Anmeldung und Daten blieben erhalten.
- [Direkter APK-Download](https://github.com/Apropo1710/HomePilot/releases/download/latest/HomePilot.apk)

## 2. Branches und Pull Requests

- Offene PRs: **keine**. PR #1 (`feat/roidmi-eve-plus-options`) am 05.11.2026 gemergt; PR #2 (`docs/status-refresh-2026-11-16`) ohne Merge geschlossen.
- Remote-Branches: `main` und `test/startseite` (Testversion „Startseite“, Nutzer 09.12.2026: Startseite mit „Jetzt aktiv“ und Bereichen, Menüpunkt „Mehr“, Medien-Seite für den Adapter `sofabaton.0`). Der Branch baut über `.github/workflows/test-version.yml` die Debug-APK „HomePilot Test“ (App-ID `de.homepilot.app.test`, eigenes Icon, ohne Update-Hinweis, Push und ToDo-Wecker) und legt sie ins Vorab-Release `test-startseite`. Nach der Entscheidung des Nutzers wird er ohne diesen Workflow nach `main` übernommen oder gelöscht. `feature/bambu-status` am 28.11.2026 gelöscht.
- Releases: `latest` (Produktion, `HomePilot.apk`, vom Updater gelesen) und das Vorab-Release `test-startseite` (`HomePilot-Test.apk`, wird mit dem Test-Branch gelöscht).
- Workflows: `.github/workflows/android.yml` baut bei Push auf `main` (außer `[skip ci]`) die Release-APK, veröffentlicht sie im Release `latest` und pflegt den automatischen Block oben. `.github/workflows/branch-validation.yml` prüft andere Branches (Unit-Tests, Release-Kotlin-Kompilierung) ohne APK oder Veröffentlichung. `.github/workflows/docs-guard.yml` prüft bei jedem Push und täglich, dass `PROJECT_STATUS.md` die einzige Statusdatei bleibt.

## 3. Offene Punkte

1. Kopplung zweier realer Smartphones und Abgleich von Raum, Gerät und Favorit zwischen ihnen; Einrichtung per QR-Code.
2. Roidmi EVE Plus: gezielter Hardwaretest einer Zeitplan-Schreibänderung (Synchronisation in beide Richtungen ist bestätigt).
3. Wartungs-Resets (X20+ und EVE Plus) am realen Gerät verifizieren.
4. MOVA: Anfahren des Wartungspunkts praktisch bestätigen.
5. Hue-Lampen (1.31.3/1.31.4): Schalten, Helligkeit, Farbtemperatur, Farbe und Farbauswahl am Gerät prüfen (Fall „Schrank“/`hue.0.Anrichte`).
6. BambuLab-Drucker: Statusseite und Druckverlauf am Gerät prüfen; der Druckverlauf im Adapter BambuLab Connect (auf `main`, PR #23) ist noch nicht am Drucker getestet.
7. ToDo-Liste (1.33.0): am Gerät prüfen – Anlegen/Sortieren, Erinnerung in der App und als Push (auch bei geschlossener App und nach Neustart), „Erneut erinnern“, „Fälligkeit verschieben“, „Erledigt“ aus der Benachrichtigung; Abgleich persönlicher und gemeinsamer ToDos zwischen zwei Konten/Smartphones über ioBroker.
8. 1.36.0 am Gerät prüfen (Changelog am 01.12.2026 bestätigt): Beenden-Frage (Zurück auf der Startseite), „Zu Einstellungen“ im Update-Hinweis springt zur Update-Kachel, scrollbarer Druckverlauf, Vorschaubilder und MakerWorld-Link/-Suche (Suchadresse `makerworld.com/de/search/models?keyword=` ungeprüft). Vorschaubilder brauchen BambuLab Connect ab PR #25; am 06.12.2026 am Gerät bestätigt (A1 Mini 2 aus der Handy-App, X1CC vom PC nach Adapter-PR #32), ebenso die Kammertemperatur des X1CC (Adapter-PR #31).
9. 1.36.2 am Gerät prüfen: Update 1.36.2 → nächste Version ohne GitHub-Anmeldung auf beiden Handys (Installationsdialog öffnet sich). 1.36.2 selbst kommt noch über den bisherigen, angemeldeten Updater.
10. 1.37.0/1.37.1 am Gerät prüfen (mit Roidmi-Adapter 0.1.84): Rückmeldung bei Steuerungs-Knöpfen (X20+, Roidmi, MOVA) und Roidmi-Raumreinigung; ToDo-Zeile „Erneut: …“.
11. 1.38.0/1.38.1 am Gerät prüfen: Favoriten-Stern auf den Gerätekarten im Raum; Favoriten mit vollständigen Gerätekarten (Helligkeit, Lichtfarbe, Leistung, Sortieren per Ziehen); Frischwasser-Kachel ohne „gelernt“/„zuletzt aufgefüllt“.
12. 1.38.2 am Gerät prüfen: ToDo-Haken statt Kreis, Bestätigungsfrage beim Abhaken und Wiederöffnen.
13. 1.39.1 am Gerät prüfen (mit Roidmi-Adapter 0.1.93): X20+-Wartungs-Reset zeigt „wird zurückgesetzt …“ und nach wenigen Sekunden den neuen Wert.
14. 1.39.0 am Gerät prüfen (mit Roidmi-Adapter 0.1.92): Knopf „Starten“ für die Selbstreinigung der Station in der X20+-Wartungskarte (Bestätigung mit Schritten, nur in der Station, Rückmeldung grün bei Status 30) und „Letzte: …“. Der Befehl selbst ist im Adapter am Gerät bestätigt (05.12.2026), der Weg über die App nicht.
15. 1.40.0: Update-Kachel unten, Sprung aus dem Update-Hinweis und Vorschaubild-Zoom am 06.12.2026 am Gerät bestätigt. Kammertemperatur beim A1 Mini ausgeblendet am 06.12.2026 bestätigt (Adapter-PR #34). Offen: kein „Auf MakerWorld suchen“ bei eigenen Modellen. Vorschaubild am H2C am 06.12.2026 bestätigt (Adapter-PR #36).
16. 1.42.0 am Gerät prüfen: FRITZ!Box-Kachel und -Seite (Anrufliste, Hervorhebung neuer verpasster Anrufe, Neustart), Energie-Ansicht „Verbraucht gerade Strom“, Update-Schalter in der Update-Kachel.
17. 1.43.0 am Gerät prüfen: Push-Einstellungen, Hintergrunddienst (dauerhafte Anzeige, Start nach Neustart), Waschmaschinen-Nachricht beim Heimkommen und mit „Auch zu Hause“, Wasseralarm bei geschlossener App, neue Icons (Statusleiste/Nachricht je Hersteller). Version des device-reminder-Adapters beim Nutzer ist unbekannt; erwartet wird `device-reminder.0.<Gerät>.last operations` (JSON mit `end` „TT.MM.JJJJ hh:mm:ss“).

### Sammelliste fürs nächste Update (wird gebündelt umgesetzt)

- 3D-Drucker, Fortschrittszeile (Nutzer 08.12.2026): „Noch“ und „Fertig“ großschreiben; zwischen Fertig-Uhrzeit und „Schicht“ fehlt der Trenner „·“ (heute „fertig 22:51 Schicht 867/1262“).
- Update-Kachel (`GithubUpdateCard`): Hinweistext „Nur dieses Handy. Diese Kachel zeigt neue Versionen trotzdem immer an.“ unter dem Schalter „Beim App-Start nach Updates suchen“ entfernen (Nutzer 08.12.2026; reine Designänderung, Abschnitt 5).

## 4. Funktionsumfang

### Grundfunktionen
- Verbindung ausschließlich über ioBroker-WebSocket `ws.0` (Standard `ws://<IP>:8084`, `wss://` möglich). Simple API/HTTP (Port 8087) wird nicht verwendet.
- Geräteerkennung (Shelly, Hue automatisch; Tuya u. a. per manueller Suche), Räume anlegen/umbenennen/löschen, Geräte umbenennen, zuordnen, verschieben und ausblenden, Raumauswahl-Kachel, aufklappbare Einstellungsbereiche.
- Kacheln umsortieren (seit 1.31.11 überall einheitlich per Gedrückthalten und Ziehen): Startseite, Raumansicht der Startseite, Favoriten, Energie, Lichter, Geräte, Räume, Raum-Menü, Einstellungen, 3D-Drucker sowie die Detailseiten von MOVA, Roidmi EVE Plus und X20+. Gemeinsame Komponente `ReorderableCards`; die Reihenfolgen liegen in den Einstellungen und werden mit dem Benutzerprofil synchronisiert.
- Automatische Trennung im Hintergrund nach 15/30/60 Minuten oder nie; Wiederverbindung beim Zurückkehren in die App.
- Kopfbereich (HomePilot-Titel, Verbindungsstatus, Zurück) bleibt auf allen Seiten beim Scrollen oben stehen (seit 1.31.1).
- Appweiter Schalter „Diagnosetexte anzeigen“ (Standard aus) für technische Adapter-Rückmeldungen.
- Startup-Updatehinweis mit „Zu Einstellungen“/„Später“, seit 1.41.0 je Handy abschaltbar (Schalter seit 1.42.0 unten in der Update-Kachel); Die Update-Kachel steht seit 1.40.0 als feste Kachel ganz unten in den Einstellungen (nicht mehr in „App-Einstellungen“); „Zu Einstellungen“ scrollt dorthin (Nutzerfreigaben 01.12. und 05.12.2026, nur Navigation/Position). Download und Installation nur in den Einstellungen.
- Zurück auf der Startseite (sonst würde die App schließen) fragt seit 1.36.0 „HomePilot beenden?“; die Home-Taste ist nicht betroffen.
- Changelog (seit 1.36.0): App-Einstellungen → „Changelog“, aufklappbar, auf 60 % Bildschirmhöhe begrenzt und scrollbar. Quelle `app/src/main/assets/changelog.md` in Alltagssprache (Überschrift `## <Version> – <Datum>`, Punkte mit `- `), Einträge ab 1.30.0; am Gerät bestätigt 01.12.2026. Der Gradle-Task `checkChangelog` (vor `preBuild`) bricht den Build ab, wenn für `versionName` kein Eintrag existiert.

### Konten, Konfiguration und Smartphone-Abgleich (seit 1.30.0)
- HomePilot-Konten (Administrator/Benutzer) mit lokaler Anmeldung, Passwörter nur als PBKDF2-Hash. Ohne lokale Konten automatische Übernahme aus ioBroker; sonst Adresseingabe oder QR-Einrichtung (Admin: Einstellungen → Benutzereinstellungen → „Anderes Smartphone einrichten“, 10 Minuten gültig).
- Speicherung in ioBroker: `0_userdata.0.HomePilot.accounts`, `…config` (Räume, Gerätenamen, Zuordnungen, Gerätetypen, ausgeblendete Geräte, übernommene Hue-Lampen) und `…profiles.<user>` (Favoriten, Reihenfolgen, Hintergrund-Timeout). Abgleich beim Verbinden und alle 30 s; höhere Revision gewinnt, dann neuere Änderungszeit, dann Inhalts-Digest.
- Smartphone-Kopplung per Ein-Scan-QR (Android-Keystore-ECDSA, signierte Speicherbestätigung), Paket `de.homepilot.app.sync` als Portierung aus KlimaPilot (`_homepilot-sync._tcp.`, Protokoll-Magic `HPT1`). Abgleich gekoppelter Geräte im Vordergrund alle 30 s; TCP authentifiziert, aber unverschlüsselt (Nutzerentscheidung, nur Heimnetz).
- Nicht umgesetzt aus dem früheren Entwurf: getrennte Sicherungsstände `backup.*` und ioBroker-ACL-Trennung pro Benutzer. Rollen werden in der App über die HomePilot-Konten abgebildet.

### Saugroboter und Mähroboter
- **Xiaomi X20+** (`roidmi.0.x20Plus.*`): Detailseite mit Start/Fortsetzen, Pause, Station, Reinigungsart (Reihenfolge wie Xiaomi Home: Saugen, Saugen und Wischen, Wischen, Saugen vor Wischen), Saugleistung, Wasserstufe, Teppich-Boost, Raumreinigung, Frischwasserkarte (Schätzung des Roidmi-Adapters ab 0.1.80 aus `water.*`: Füllstand, noch wischbare Fläche, gelernt oder Herstellerwert, letztes Auffüllen; Knopf „Aufgefüllt“ mit Bestätigung setzt `water.refilled`, seit 1.31.9), Wartungskarte mit Reset (mit Bestätigung) und Selbstreinigung der Station (Knopf `control.stationSelfClean` mit Bestätigung, nur im Status 6/8/13; „Letzte: …“ aus `status.lastStationSelfClean`, seit 1.39.0), Zeitpläne anzeigen, aktivieren und bearbeiten (Synchronisation in beide Richtungen bestätigt mit 1.29.120 und Adapter 0.1.63). Status kommt aus `status.statusText`; Faultcodes nur bei gemeldetem Fehler.
- **Roidmi EVE Plus** (`roidmi.0.*`): Status, Start/Pause/Stop/Station, Saug- und Wasserstufe, Reinigungsoptionen (`individual`, `doubleClean`, `pathType`), Raumreinigung über `control.cleanRooms`, Wartungskarte mit Reset, Zeitplaneditor mit Konfliktprüfung und Readback (Hardwaretest der Schreibänderung offen).
- Rückmeldung „Reinigung gestartet“ bei beiden Robotern direkt an den Reinigungsbereichen; bestätigte Meldung verschwindet nach 5 s, Fehler bleiben sichtbar. Standard-Kartenreihenfolge (umsortierbar): Status → Steuerung → Einstellungen → Reinigungsbereiche → (X20+: Zeitpläne → Frischwasser) → Wartung.
- **MOVA**: Mäher-Kachel und Wartungsbereich (Messer- und Gerätewartung).

### 3D-Drucker (BambuLab, seit 1.31.0)
- Nur Anzeige, keine Steuerung (Nutzerentscheidung). Eigene Seite „3D-Drucker“ über einen eigenen Menüpunkt in der unteren Leiste (seit 1.31.1; keine Startseiten-Kachel mehr). Drucker werden aus den Geräteobjekten von `bambulab-connect.0` gelesen; Aktualisierung alle 10 s, solange die Seite offen ist, Verlauf beim Öffnen und jede Minute. Es werden nur ioBroker-Zustände gelesen, keine Druckerabfragen ausgelöst.
- Angezeigt: `status.gcode_state`, `info.connection`, `print.mc_percent`, `print.mc_remaining_time`, `print.finishTime`, `print.subtask_name`, `print.layer_num`/`total_layer_num`, `temperature.nozzle_temper`/`bed_temper`/`chamber_temper`, `hms.hmsErrorCode`.
- Druckverlauf aller Drucker aus `<Drucker>.history.jobs` (vom Adapter geschrieben, letzte 50 pro Drucker), seit 1.36.0 in einem Bereich von etwa halber Bildschirmhöhe, darin scrollbar. Fehlt der Datenpunkt, zeigt die App einen Hinweis statt eines leeren Verlaufs. Drucke, die enden, während der Adapter nicht läuft, fehlen im Verlauf.
- Vorschaubild und Modelldaten (seit 1.36.0): Felder `previewFile`, `title`, `designer`, `makerWorld`, `designId` aus `history.jobs` und `<Drucker>.history.current` (laufender Druck). Bild per ws.0 `readFile64` aus `bambulab-connect.0.previews/<previewFile>`, einmal pro Seitenaufruf, ohne Bild ein Platzhalter. MakerWorld: mit `designId` Link `https://makerworld.com/models/<designId>` (H2C, X1C), sonst bei `makerWorld` eine Suche nach dem Titel (A1 Mini meldet keine `design_id`); eigene Modelle ohne Link. Die 3MF enthält keine Modellnummer, nur ein Kürzel (`DesignModelId`); keine inoffizielle MakerWorld-/Cloud-API.

### ToDo-Liste (seit 1.32.0)
- Eigener Menüpunkt „ToDo“ in der unteren Leiste; Reihenfolge: Zuhause, Favoriten, 3D-Drucker, ToDo, Einstellungen. Energie ist seit 1.33.0 kein Menüpunkt mehr, sondern Startseiten-Kachel „Energie“ (umsortierbar) und Knopf „Energieseite“ in den Geräte-Einstellungen.
- Listen (seit 1.33.0): persönliche Liste pro HomePilot-Konto und eine gemeinsame Liste für alle Konten; beim Anlegen/Bearbeiten wählbar („Nur für mich“/„Gemeinsam“), Filter Alle/Meine/Gemeinsam, gemeinsame ToDos zeigen „von <Name>“. ioBroker: `0_userdata.0.HomePilot.todos.shared` und `…todos.users.<benutzer>` (JSON, `schemaVersion` 1, `items` + Löschmarken `deleted`). Zusammenführung eintragsweise: neuere `updatedAt` gewinnt, Löschmarken (90 Tage) verhindern Wiederauferstehen. Abgleich beim Anmelden, 1,5 s nach lokaler Änderung, alle 30 s und mit gekoppelten Smartphones (Snapshot-Feld `todos`). Eigene Reihenfolge (`todoOrder`) liegt im Benutzerprofil. Erinnerungszustand („erinnert“, „erneut erinnern“) gilt nur pro Smartphone; gemeinsame ToDos erinnern auf jedem Smartphone. Bei geschlossener App gilt der zuletzt abgeglichene Stand.
- Anlegen und Bearbeiten seit 1.36.1 als eigene Seite (`HomePilotFullScreenPage` in `HomePilotDialog.kt`, Ebene über der App mit Schließen, Titel und „Speichern“ oben, Abstand zu Systemleisten und Tastatur) statt Dialog – im Dialog blieb bei offener Tastatur zu wenig Platz (Nutzerwunsch 01.12.2026; am Gerät vom Nutzer bestätigt 01.12.2026).
- ToDo: Name (Pflicht), Dringlichkeit (Niedrig, Normal, Hoch, Dringend), Beschreibung und Fälligkeit (Datum + Uhrzeit) optional. Sortierung nach Fälligkeit, Dringlichkeit, Name, Erstelldatum (auf-/absteigend) oder eigener Reihenfolge (Gedrückthalten und Ziehen, `ReorderableCards`, Schlüssel `todoOrder`). Erledigte in einem aufklappbaren Bereich, wieder öffnen oder gesammelt löschen.
- Erinnerungen relativ zur Fälligkeit, seit 1.35.0 mehrere gleichzeitig (bei Fälligkeit, 5/15/30 Min., 1/2 Std., 1/2 Tage, 1 Woche, eigene Zeitpunkte; Feld `reminders`, zusätzlich `reminderMinutesBefore` = kürzester Vorlauf für ältere Versionen). Zeitpunkte, die beim Speichern schon vorbei sind, entfallen; „Erneut erinnern“ kommt zusätzlich zu den weiteren Erinnerungen; nach dem Ändern von Fälligkeit/Erinnerungen beginnt der Erinnerungszustand neu. Auslösung über `AlarmManager` (exakt per `USE_EXACT_ALARM`, bis Android 12L `SCHEDULE_EXACT_ALARM`), Neuplanung bei App-Start, nach Neustart und nach App-Update (`TodoRescheduleReceiver`); verpasste Erinnerungen kommen sofort.
- Push-Benachrichtigung (Kanal `homepilot_todo`) mit „Erledigt“ und „Später / Verschieben“ (öffnet die App). In der App erscheint die Erinnerung als Dialog auf jeder Seite: „Erneut erinnern“ (wählbarer Zeitraum), „Fälligkeit verschieben“ (um Zeitraum oder neues Datum/Uhrzeit), „Erledigt“, „Schließen“.
- Einstellungen → „Push-Nachrichten“ (seit 1.34.0 als „Erinnerungen“, seit 1.43.0 umbenannt, Abschnitt „Einrichtung“): prüft Benachrichtigungen, ToDo-Kanal, pünktliche Alarme und Akku-Einschränkung und öffnet jeweils die Systemeinstellung; bei Xiaomi/Redmi/Poco, Huawei/Honor, Oppo/Realme, OnePlus und Vivo Hinweis und Knopf für „Autostart“ (nicht prüfbar). Test-Erinnerung sofort oder per Wecker in 1 Minute (bei geschlossener App).
- Lokale Kopie in `SharedPreferences` `homepilot_todos`; die Liste aus 1.32.0 wird beim ersten Anmelden in die persönliche Liste übernommen. Code in `Todo.kt`.

### FRITZ!Box (seit 1.42.0)
- Über den ioBroker-Adapter `tr-064` (Instanz `tr-064.0`, beim Nutzer 4.3.0). Startseiten-Kachel „FRITZ!Box“ (umsortierbar, zählt neue verpasste Anrufe) öffnet die Seite `Tab.FRITZBOX`.
- Anrufliste aus `tr-064.0.calllists.all.json` (Adapter-Einstellung „Anruflisten“ → Alle → JSON; Anzahl dort einstellen). Seit 1.44.0 alle Anrufe der Adapterliste direkt untereinander (kein eigener Scrollbereich); Nummer und „Art · Dauer“ (kurz, `fritzDurationLabel`) umbrechen statt abschneiden. Lesen aus ioBroker alle 30 s bei offener Seite, alle 60 s auf der Startseite. Verpasst = `type` 2/10.
- „Neu“ gilt je Handy (nicht synchronisiert): höchste angesehene ID verpasster Anrufe in `fritzLastSeenMissedId`; beim ersten Start gelten vorhandene Anrufe als gesehen. Öffnen der Seite markiert als gesehen, die Hervorhebung bleibt bis zum Verlassen.
- **Adapter 4.x liest die Anrufliste nur beim Start und nach einem Anruf, den der Anrufmonitor meldet** (`callmonitor.lastCall.timestamp`). Damit sie aktuell bleibt, müssen „Anrufmonitor aktivieren“ im Adapter und der Anrufmonitor der FRITZ!Box (`#96*5*`) an sein.
- Neustart: `tr-064.0.states.reboot` = true nach Bestätigungsdialog.
- Gäste-WLAN (seit 1.45.0): Schalter auf `tr-064.0.states.wlanGuest` (Adapter liest den Zustand regelmäßig, App alle 15 s bei offener Seite). QR-Code im Standardformat `WIFI:T:WPA;S:…;P:…;;` nur bei eingeschaltetem Gäste-WLAN. **tr-064 4.x liefert weder Namen noch aktuelles Passwort** (`wlanGuestPassword` ist nur ein Schreib-Datenpunkt zum Setzen), deshalb seit 1.45.1 von einem Admin unter Einstellungen → „FRITZ!Box“ (Bereich nur für Admins) eintragen; gespeichert in der gemeinsamen Einrichtung (`HomePilotSharedConfig.guestWifiSsid`/`guestWifiPassword`, optionale Felder) und damit über ioBroker und gekoppelte Handys für alle sichtbar; lokale Kopie in `fritzGuestSsid`/`fritzGuestPassword` (übernimmt die Werte aus 1.45.0). Ein älterer Stand ohne Werte überschreibt vorhandene nicht. Passwort steht damit im ioBroker-Datenpunkt der Einrichtung (Nutzer: nur er hat ioBroker-Zugriff). Schalter am Gerät bestätigt (08.12.2026).

### Energie – „Verbraucht gerade Strom“ (seit 1.42.0)
- Tippen auf „Aktuelle Gesamtleistung“ öffnet `ActivePowerPage` (`HomePilotFullScreenPage`): Geräte ab 2 W (`ACTIVE_POWER_THRESHOLD_W`), sortierbar nach Verbrauch oder Name (je Handy, `activePowerSort`), Zeile „Standby unter 2 W“, damit die Summe zur Gesamtleistung passt. Die Gesamtleistung ist die Summe der gemessenen Geräte (kein Hauszähler), eine Zeile „Nicht zugeordnet“ entfällt deshalb.

### Schiebeschalter (seit 1.44.0)
- `HomePilotSwitch.kt`: paketeigene `Switch(...)` (0,8-fach, Fläche 44×32 dp) hat Vorrang vor `material3.*`, gilt damit für alle unqualifizierten Aufrufe. Seit 1.44.1 auch der Schalter in `GithubUpdateCard` (reine Designänderung, Abschnitt 5).

### App-Verbindung im Hintergrund (seit 1.44.2)
- Die App trennt ihre eigene ioBroker-Verbindung (`subscribe("*")`, Lebenszeichen 5 s, Zustandsabgleich alle 8 s) 1 Minute nach `ON_STOP` (`BACKGROUND_DISCONNECT_MS`), beim `ON_RESUME` sofortiger Neuaufbau. Die frühere Einstellung „Verbindung im Hintergrund“ (15/30/60 Min./nie) ist entfernt; das Profilfeld `disconnectTimeoutMinutes` bleibt nur wegen älterer Versionen (prüfen auf 15/30/60/0) erhalten, wird geschrieben (Standard 30) und ignoriert. Grund: Der Push-Dienst hielt den Prozess am Leben, dadurch lief die volle App-Verbindung bis zu 30 Minuten im Hintergrund (Akku).

### Push-Nachrichten (seit 1.43.0)
- `Push.kt`: `PushSettings` (je Handy, Prefs `homepilot`): Hauptschalter `pushEnabled`, Arten `pushTodo`/`pushWater`/`pushAppliance` (Standard an), `pushApplianceAtHome` (Standard aus), gefundene Geräte `pushApplianceDevices`, abgeschaltete Geräte `pushApplianceMuted`. ToDo-Erinnerungen und Wasseralarm (App und Dienst) prüfen `PushSettings.allowed`. Einstellungen: Bereich „Push-Nachrichten“ (`TodoReminderSettingsSection` + `PushTypeSettings`); „Einrichtung“ seit 1.44.0 allgemein: Benachrichtigungen, eine Zeile „Kanäle“ über `PushType.channelId` aller eingeschalteten Arten, „Hintergrunddienst“ (`HomePilotPushService.state`, nur im App-Prozess), pünktliche Zustellung, Akku, Autostart; kurze Statuszeilen; „Test-Nachricht“ über den ToDo-Kanal.
- `HomePilotPushService` (Vordergrunddienst `specialUse`, Kanal `homepilot_background` IMPORTANCE_MIN) läuft nur, wenn Hauptschalter an und Wassermelder oder Haushaltsgeräte an sind (`HomePilotPushService.sync` bei App-Start, Schalteränderung, Neustart/App-Update über `TodoRescheduleReceiver`). Eigene ioBroker-Verbindung (Adresse aus `server`) nur bei echtem WLAN (seit 1.45.0 `registerNetworkCallback` für WLAN mit `NOT_VPN`, VPN zählt nie) und seit 1.44.2 nur im Heimnetz (IPv4 der ioBroker-Adresse im Netz einer eigenen Adresse; bei Hostname immer versuchen), Wiederverbindung höchstens alle 120 s (`IoBrokerSocket.maxReconnectDelayMs`), Lebenszeichen seit 1.44.1 nur alle 60 s (`pingIntervalMs`, App selbst weiter 5 s; Verbindung gilt nach `max(60 s, 2 × Intervall + 10 s)` ohne Antwort als verloren). Abonniert nur Wassermelder `FLOOD_STATE_ID` und `device-reminder.0.*`; keine Abfragen an Geräte. Ohne Fernzugriff gibt es unterwegs keine Wasser- oder Gerätemeldungen.
- Haushaltsgeräte: Ende = neuester `end`-Eintrag aus `device-reminder.0.<Gerät>.last operations`; je Gerät gemeldetes Ende in `pushApplianceHandled` (beim ersten Lesen still übernommen). Beim Verbinden (Heimkommen) eine gemeinsame Nachricht für alle neuen Enden; live zu Hause sofort nur mit „Auch zu Hause“, sonst still als erledigt. Gleiche Nachrichten-ID, daher nie mehrere.
- Icons: `ic_stat_homepilot` (weißes Haus, Statusleiste), farbiges Logo mit Abzeichen `ic_badge_bell`/`ic_badge_water`/`ic_badge_laundry` als großes Bild (`HomePilotNotify.largeIcon`).

## 5. Updater – absolute Sperre

**Der HomePilot-Updater darf niemals verändert werden**, auch nicht nebenbei bei Feature-Arbeiten, Fehlerkorrekturen oder Aufräumarbeiten. Nur eine ausdrückliche, konkrete Nutzeranweisung, die genau die gewünschte Updater-Änderung benennt, hebt die Sperre auf.

Geschützt sind: Updateprüfung und Versionsvergleich, GitHub-Abruf, APK-Download und Paketprüfung, Installer-Übergabe (Intent, MIME-Type, FileProvider, URI, Flags, ClipData), Manifest-Berechtigungen, Signierung/Keystore, die Abläufe der Update-Oberfläche und des Startup-Hinweises (wann geprüft, geladen, installiert, hingewiesen wird) sowie die Release-Logik in `android.yml`.

**Ausnahme Design (Nutzerfreigabe 08.12.2026, dauerhaft):** Rein optische Änderungen an Update-Kachel und Startup-Hinweis – Farben, Größen, Abstände, Texte, Anordnung, Schalter-/Knopfgröße – sind ohne gesonderte Freigabe erlaubt, solange Update-Code und Update-Vorgang (Prüfung, Download, Installation, Zeitpunkte, Auslöser) unverändert bleiben. Im Zweifel gilt die Sperre.

**Geräte-getesteter Referenzstand: 1.30.2 / 193.** `ACTION_VIEW` + `application/vnd.android.package-archive` + FileProvider + `FLAG_GRANT_READ_URI_PERMISSION` + `FLAG_ACTIVITY_NEW_TASK` + `ClipData` und **`REQUEST_INSTALL_PACKAGES` im Manifest** (identisch mit KlimaPilot). Ohne die Berechtigung öffnet „Update laden“ keinen Installationsdialog – sie darf auch bei einer Play-Protect-Warnung nicht entfernt werden.

**Ohne GitHub-Anmeldung seit 1.36.2 (01.12.2026, ausdrückliche Nutzeranweisung, wie KlimaPilot 0.5.52):** Das Repo ist öffentlich. `GithubPrivateUpdates.kt` (Device-Flow, Zugriffs-/Erneuerungsschlüssel) → `GithubUpdates.kt`: Release-Abfrage und APK-Download ohne `Authorization`, gleiche Endpunkte, Versionslesung und Größenprüfung; alte Schlüssel (`homepilot_github`) und der Keystore-Eintrag `homepilot_github_token_key` werden beim ersten Abruf gelöscht. `GithubUpdateCard.kt`: „Mit GitHub verbinden“ und Code-Anzeige entfernt, Prüfung beim Öffnen, „Nach Updates suchen“ immer sichtbar; Startup-Hinweis prüft ohne Anmeldung. **APK-Prüfung und Installationsablauf (`ACTION_VIEW` + FileProvider + ClipData, Manifest) unverändert.** Grenze: 60 GitHub-API-Abfragen pro Stunde je Internetadresse (alle Geräte im Haushalt zusammen; 1 je Start, 1 je Öffnen der Einstellungen, 2 je Update). Wird das Repo wieder privat, funktionieren Updates nicht mehr.

Arbeitsweise:
- Jeden Diff auf direkte und indirekte Updater-Änderungen prüfen; bei möglichem Konflikt anhalten und den Nutzer informieren.
- Für installierbare Versionen `versionName` und `versionCode` erhöhen; Signatur muss zur installierten App passen.
- Download-Erfolg ist kein Nachweis für den Installationsdialog. Updater, Play Protect und Installation gelten nur durch Gerätetest des Nutzers als bestätigt, nicht durch CI.

## 6. Verbindliche Regeln

- Alles direkt auf `main`, keine Feature-Branches; Updates über den In-App-Updater (Nutzerentscheidung 28.11.2026). Keine separaten Testversionen – Ausnahme nur auf ausdrücklichen Wunsch, derzeit `test/startseite` (Abschnitt 2).
- Vor Änderungen aktuellen Stand von `main` und betroffenen Code lesen; Änderungen klein und gezielt; Diff vor dem Push prüfen; danach Produktionsbuild und Release kontrollieren.
- Reine Dokumentationscommits auf `main` mit `[skip ci]` kennzeichnen.
- Nichts als gebaut, getestet oder funktionierend darstellen, was nicht tatsächlich verifiziert ist.
- HomePilot und KlimaPilot strikt getrennt behandeln; Klimaanlagenfunktionen nicht in HomePilot voraussetzen.
- Neue Stände in die passenden Abschnitte dieser Datei einarbeiten und überholte Aussagen ersetzen, keine zusätzlichen Abgleich-Abschnitte anhängen.
- Arbeitsregeln für Menschen und KI-Werkzeuge stehen zusätzlich in `AGENTS.md` (`CLAUDE.md` verweist darauf).
- Version, Build und Release-Stand nicht von Hand pflegen – sie stehen nur im automatischen Block.
- **Jede neue Version braucht einen verständlichen Eintrag in `app/src/main/assets/changelog.md`** (für Nutzer, ohne Technikbegriffe); der technische Verlauf bleibt in Abschnitt 8. Ohne Eintrag schlägt der Build fehl.
- Formulare mit vielen Feldern als ganze Seite mit `HomePilotFullScreenPage` statt als Dialog.
- Steuerbefehle an Roboter zeigen ihre Rückmeldung mit `RobotCommandWatch`/`RobotCommandFeedback` (sichtbar, nicht nur in Technikdetails) und prüfen den echten Gerätestatus; keine zusätzliche Daueranfrage.
- **Alle Dialoge mit `HomePilotDialog` (`HomePilotDialog.kt`) bauen – nie `AlertDialog` oder `Dialog`.** `HomePilotDialog` wird als Ebene in der App gezeichnet (`HomePilotDialogHost` um den App-Inhalt), hält Abstand zu Statusleiste, Android-Navigation und Tastatur und scrollt Inhalt samt Knöpfen. Ein eigenes Android-Dialogfenster (auch `AlertDialog` oder `Dialog` mit `decorFitsSystemWindows = false`) hat zweimal dazu geführt, dass die Tastatur „Speichern“ verdeckt und der Dialog hinter der Android-Navigation verschwindet (Nutzerbeschwerden 30.11.2026). Im Dialog-Inhalt kein eigenes `verticalScroll`/`heightIn`.
- **Unten immer Abstand zur Android-Navigation** (`navigationBarsPadding()` bzw. Insets wie in der Hauptansicht): Die App läuft randlos (targetSdk 35); nichts darf hinter der Navigationsleiste verschwinden, und die Leiste muss aussehen wie im Rest der App (nicht abgedunkelt oder überdeckt). Gilt für jede neue Seite, Ebene, Liste und jeden Dialog.
- Auswahlknöpfe so anlegen, dass Beschriftungen nicht abgeschnitten werden.

## 7. Technische Entscheidungen und Grenzen

- Hue (`hue.0`, seit 1.31.3): Als Lampe gilt nur der `on`-Datenpunkt einer Lampe (`switch.light`) oder Gruppe (mit `anyOn`/`bri`); `anyOn`, `allOn`, Szenen und Sensor-Schalter werden nicht mehr als Lampen angeboten. Früher übernommene Nebendatenpunkte werden beim Verbinden auf `on` daneben umgestellt (Name, Raum, Art, Favorit wandern mit). Der Adapter führt `ct` in Kelvin, `hue` in 0–360°, `sat` und `bri` in 0–254; die App rechnet entsprechend um. Im Dialog „Gerät bearbeiten“ steht der verwendete Datenpunkt. Seit 1.31.4 gibt es bei Hue-Lampen auf Startseite, Raum- und Lichtseite ein Auswahlmenü „Lichtfarbe auswählen“ (Warmweiß 2700 K, Weiß 4000 K, Kaltweiß 6500 K, Rot, Orange, Gelb, Grün, Türkis, Blau, Violett, Pink); eine ausgeschaltete Lampe wird dabei eingeschaltet. Seit 1.31.7 gibt es keine Regler mehr für Farbtemperatur, Farbton und Sättigung; Farben nur über das Menü, Helligkeit weiter per Regler (Nutzerwunsch). Seit 1.31.8 zeigt der Knopf die aktuelle Lichtfarbe („Lichtfarbe: Warmweiß“): im Weißton-Modus (`colormode` = ct) die nächstliegende Weißstufe nach Kelvin, sonst die nächstliegende Farbe nach Farbton, kaum gesättigt gilt als Weiß; eine gerade gewählte Farbe steht sofort da. Seit 1.31.5 heißen neu gefundene Hue-Lampen ohne „.on“, Licht- und Geräteseite zeigen Geräte ohne Raum (Raummenü „Ohne Raum“, Geräteseite seit 1.31.6), und jede Kachel der Raumansicht auf der Startseite hat einen Bearbeiten-Stift.

- `ws://` ohne Zertifikat im vertrauenswürdigen Heimnetz ist ausdrücklich gewollt; WSS/TLS wird nicht erzwungen.
- SENEC/Energiefluss-Adapter nicht als Datenquelle einplanen (Last).
- Klimaanlage ist installiert und wird über KlimaPilot (u. a. mit ioBroker-Skripten) gesteuert; der Adapter `mhi-wfrac` ruht (Nutzer 01.12.2026). Klimafunktionen nicht in HomePilot einbauen oder voraussetzen.
- Hue-Bewegungsmelder im Flur vorerst nicht einplanen.
- Waschmaschine verwaltbar, aber kein Testgerät; schaltbar ggf. später, ohne eigenen Release-Anlass.
- Roboter: keine zusätzlichen zyklischen Abfragen; Schreib- und Prüfoperationen nur bei Nutzeraktion. Keine Werte erfinden, die der Adapter nicht liefert (z. B. m² beim EVE Plus, Wischmopp-Zähler beim EVE Plus).
- Plugin-System nur als langfristige Idee.

## 8. Verlauf (kompakt)

- **05.12.2026 – 1.39.1:** X20+-Wartungs-Reset: Zeile zeigt „wird zurückgesetzt …“, App liest die Verschleißwerte danach dreimal im Abstand von 3 s aus ioBroker (`loadMaintenance`, keine Roboterabfrage); der Adapter 0.1.93 liest das Teil direkt nach dem Reset einmal nach. Anlass: Filter-Reset zeigte die 100 % erst nach bis zu 10 Minuten (Nutzer 05.12.2026).
- **05.12.2026 – 1.39.0:** X20+-Wartungskarte: Zeile „Selbstreinigung der Station“ mit „Letzte: heute/gestern/vor N Tagen“ (`x20PlusSelfCleanAgo`, aus `status.lastStationSelfClean`, im 30-s-Lesezyklus aus ioBroker, keine Roboterabfrage) und Knopf „Starten“ (nur in `X20_PLUS_DOCKED_STATES` 6/8/13, Bestätigungsdialog mit den Schritten aus der Xiaomi-App, Rückmeldung grün bei Status 30, Rückmeldung in der Wartungskarte statt in der Steuerung); Statustext 30 „Selbstreinigung der Station“. Benötigt Roidmi-Adapter 0.1.92.
- **08.12.2026 – Gerätetest Nutzer:** Tuya-LED-Strip „Wand“ mit Farbauswahl und Helligkeit in HomePilot funktioniert (1.46.1). Play Protect meldet seit 08.12.2026 nachmittags wieder „Diese App ist anscheinend sicher“ (keine Einstufung als schädlich mehr).
- **08.12.2026 – 1.46.1:** Helligkeit für Tuya-Lichter über `bright_value` (min/max aus dem Objekt, sonst 10–1000); `brightnessRaw`/`brightnessPercent` ersetzen das feste Hue-`× 2,54`. Nur CI, nicht am Gerät bestätigt.
- **08.12.2026 – 1.46.0:** Tuya-Lichter: Gerätesuche erkennt ein Tuya-Gerät als Licht, wenn neben dem Schalter ein RGB-Datenpunkt (role `level.color.rgb`, z. B. `24-rgb`) und `work_mode` existieren; Weißton über `temp_value` (min/max aus dem Objekt, 0 = warm). Farbauswahl schreibt `work_mode` = colour + `#rrggbb` bzw. white + Weißton (Warm = min, Weiß = Mitte, Kalt = max). Beim Nutzer: LED-Strip „Wand“ (LSC, umgezogen nach Smart Life, `tuya.0.bffe7df4f33afac050ejn6`, Alexa über Smart-Life-Skill). Nur CI, nicht am Gerät bestätigt.
- **08.12.2026 – 1.45.3:** Fehler: Tuya-Geräte wurden beim Übernehmen nur mit Name/Raum gespeichert, nicht als übernommen; jeder Verbindungsaufbau (Shelly-Suche leert `devices`) entfernte sie, seit 1.44.2 (Trennen nach 1 Minute) also nach wenigen Minuten. Jetzt `importedDevices` in Prefs und gemeinsamer Einrichtung (`HomePilotSharedConfig.importedDevices`, optional), `restoreImportedDevices()` nach jeder Shelly-Suche und bei neuem Stand von anderen Handys. Einmalige Übernahme: Tuya-IDs mit Namen oder Raum gelten als übernommen. Vom Nutzer am Gerät gemeldet (Brunnen), Korrektur nur CI.
- **08.12.2026 – 1.45.2:** Seiten öffnen oben (Scroll-Position je `selectedTab`/`selectedRoom` statt einer gemeinsamen). Tuya-Gerätesuche: Namen von den Geräte-Objekten (`getObjectView system/device`, nur Tuya; Shelly/Hue unverändert), nur numerische DP-IDs (keine Adapter-Einstellungen wie `noLocalConnection`), bei mehreren Schaltern je Gerät „Gerät · DP-Name“. Die Suche findet nur, was der Tuya-Adapter kennt. Anrufmonitor beim Nutzer am Gerät bestätigt (`ringing` true, Anruf in der Anrufliste). Nur CI, nicht am Gerät bestätigt.
- **08.12.2026 – 1.45.1:** Zugangsdaten Gäste-WLAN in Admin-Einstellungen „FRITZ!Box“ und gemeinsamer Einrichtung (für alle Handys). Nur CI, nicht am Gerät bestätigt.
- **08.12.2026 – 1.45.0:** Gäste-WLAN-Schalter mit QR-Code auf der FRITZ!Box-Seite; Push-Dienst wertet VPN nicht mehr als Heimnetz. `BitMatrix.toBitmap` jetzt `internal`. Nur CI, nicht am Gerät bestätigt.
- **08.12.2026 – 1.44.2:** Akku: App-Verbindung 1 Minute nach Verlassen getrennt (Einstellung entfernt), Hintergrunddienst nur im Heimnetz. Nur CI, nicht am Gerät bestätigt.
- **08.12.2026 – 1.44.1:** Hintergrunddienst: Lebenszeichen alle 60 s statt 5 s (Akku, Nutzerwunsch). Kleiner Schalter auch in der Update-Kachel (reine Designänderung, Update-Code und -Vorgang unverändert). Nur CI, nicht am Gerät bestätigt.
- **08.12.2026 – 1.44.0:** Kleinere Schiebeschalter appweit (außer Updater-Kachel), Anrufliste ohne Scrollbereich und ohne abgeschnittene Zeilen, allgemeine „Einrichtung“ der Push-Nachrichten mit Zustand des Hintergrunddienstes. Nur CI, nicht am Gerät bestätigt.
- **08.12.2026 – 1.43.1:** Push-Einstellungen ohne Erklärtexte (Nutzerwunsch), nur Schalter; Warnhinweis beim Ausschalten des Wassermelders bleibt.
- **08.12.2026 – 1.43.0:** Push-Nachrichten-Einstellungen je Handy, Hintergrunddienst für Wassermelder und Haushaltsgeräte (device-reminder, Nachricht beim Heimkommen ins WLAN oder sofort), neue Nachrichten-Icons. Neue Manifest-Einträge: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, Dienst `HomePilotPushService`. Updater unverändert. Nur CI, nicht am Gerät bestätigt.
- **08.12.2026 – 1.42.0:** (1) **Ausdrücklich freigegebene Updater-Änderung (Nutzer 07.12.2026, nur diese Zeile):** Schalter „Beim App-Start nach Updates suchen“ aus „App-Einstellungen“ unten in `GithubUpdateCard` verschoben; Prüfung, Download und Installationsablauf unverändert. (2) FRITZ!Box-Kachel und -Seite (Anrufliste, Neustart) über `tr-064`. (3) Energie: Ansicht „Verbraucht gerade Strom“. `TodoChoice` ist jetzt `internal` und wird auch dort genutzt. Nur CI, nicht am Gerät bestätigt.
- **07.12.2026 – 1.41.0:** (1) **Ausdrücklich freigegebene Updater-Änderung (Nutzer 07.12.2026, nur dieser Punkt):** Schalter „Beim App-Start nach Updates suchen“ in „App-Einstellungen“, Standard an, je Handy in `homepilot_update_settings` gespeichert, nicht synchronisiert (`StartupUpdateSetting`). Aus → `StartupUpdateCheck` fragt GitHub beim Start nicht ab und zeigt keinen Hinweis. Die Update-Kachel (`GithubUpdateCard`, unverändert) prüft beim Anzeigen weiterhin automatisch (Nutzervorgabe), Download und Installationsablauf unverändert. Zweck: bei der Frau ausschalten, solange häufig Updates kommen. (2) 3D-Drucker: Fortschrittszeile als `FlowRow` – die Schichtangabe rutscht bei Platzmangel in die nächste Zeile statt die Fertig-Uhrzeit abzuschneiden (Befund A1 Mini 2, 06.12.2026). Doppelte `Divider()` am Ende der App-Einstellungen entfernt. Nur CI, nicht am Gerät bestätigt.
- **06.12.2026 – 1.40.0:** Update-Kachel (`GithubUpdateCard`, unverändert) aus „App-Einstellungen“ heraus als feste Kachel ganz unten in den Einstellungen, Startup-Hinweis klappt nichts mehr auf, springt nur dorthin (ausdrücklicher Nutzerwunsch 05.12.2026, nur Position); `BambuPreviewZoomDialog` für Vorschaubilder (Zoom 1–6×). Kammertemperatur A1 Mini und MakerWorld-Erkennung im Adapter (PR #34).
- **04.12.2026 – 1.38.2:** ToDo: Haken (`Icons.Default.Done`) statt Kreis zum Abhaken, Bestätigungsdialog beim Abhaken und Wiederöffnen (Nutzerwunsch).
- **03.12.2026 – 1.38.1:** Stern auf jeder Gerätekarte der Raumansicht (`FavoriteStarButton`, leer/gefüllt) schaltet den Favoriten um; gemeinsame Logik `toggleFavorite` für Raumansicht und Tab Favoriten.
- **03.12.2026 – 1.38.0:** Favoriten nutzen dieselbe Gerätekarte wie die Raumansicht (`DeviceItemCard`, Stern als Zusatzknopf), Pfeile zum Sortieren entfernt (Ziehen bleibt); Frischwasser-Kachel ohne „Verbrauch … gelernt“ und „Zuletzt aufgefüllt“ (`x20PlusRefillText` und Abfrage `water.lastRefill` entfernt).
- **02.12.2026 – 1.37.1:** Rückmeldung nach Roboterbefehlen schneller: App liest den Status während der gelben Meldung alle 3 s aus ioBroker (statt einmal nach 8 s); Roidmi-Adapter 0.1.84 fragt den Roboter 5 s und 15 s nach dem Befehl ab. Anlass: X20+ zeigte „Befehl gesendet“ fast eine Minute lang, obwohl er schon reinigte (Nutzer 02.12.2026).
- **02.12.2026 – 1.37.0:** `RobotCommandWatch`/`RobotCommandFeedback` für Steuerbefehle von X20+, Roidmi und MOVA (gelb gesendet → grün, sobald der ohnehin abgefragte Status passt, in 1.37.1: Status alle 3 s aus ioBroker lesen, solange gelb, höchstens 45 s, dann rot); Roidmi-Raumreinigung meldet „gestartet“ erst bei Status 4. ToDo: „Erneut:“ als eigene Zeile mit geschützten Leerzeichen, Datum ohne Jahr im laufenden Jahr.
- **01.12.2026 – 1.36.2:** Updater ohne GitHub-Anmeldung (siehe Abschnitt 5), ausdrückliche Nutzeranweisung.
- **01.12.2026 – 1.36.1:** ToDo-Formular als ganze Seite (`HomePilotFullScreenPage`) statt `HomePilotDialog`.
- **01.12.2026 – 1.36.0:** Beenden-Bestätigung bei Zurück auf der Startseite (`HomePilotDialog`); Update-Hinweis springt per `BringIntoViewRequester` zur Update-Kachel (Updater selbst unverändert); Changelog-Bereich aus `assets/changelog.md` mit Build-Prüfung; Druckverlauf begrenzt und scrollbar, Vorschaubilder (`readFile64`) und MakerWorld-Link/-Suche aus Adapterdaten (PR #25 im Adapter).
- **30.11.2026 – 1.35.1:** `HomePilotDialog` als Ebene in der App statt eigenem Android-Fenster: Speichern bei offener Tastatur erreichbar, Abstand zur Android-Navigation, Navigationsleiste unverändert. Alle Dialoge der App (auch Bestätigungen und „Benutzer anlegen“) nutzen ihn.
- **30.11.2026 – 1.35.0:** Mehrere Erinnerungen pro ToDo. Neuer tastaturfester Dialog `HomePilotDialog` für ToDo-Dialoge und alle bisherigen Dialoge mit Texteingabe (Raum hinzufügen/umbenennen, Gerät bearbeiten, Tuya-/Hue-Import, Passwort ändern/zurücksetzen); Dringlichkeit im ToDo-Dialog zweizeilig, damit „Dringend“ nicht abgeschnitten wird.
- **30.11.2026 – 1.34.0:** Einstellungsbereich „Erinnerungen“ mit Prüfung der nötigen Systemeinstellungen, Autostart-Hinweis und Test-Erinnerung. Keine neuen Berechtigungen.
- **30.11.2026 – 1.33.0:** ToDos pro Konto und gemeinsame ToDos, abgeglichen über ioBroker und gekoppelte Smartphones; Energie aus der Menüleiste auf eine Startseiten-Kachel und in die Geräte-Einstellungen verschoben, Menüschrift wieder normal groß.
- **30.11.2026 – 1.32.0:** ToDo-Liste mit Dringlichkeit, Fälligkeit, Sortierung und Erinnerungen (App-Dialog und Push, erneut erinnern, verschieben). Neuer Menüpunkt; 3D-Drucker steht jetzt rechts neben Favoriten. Neue Manifest-Einträge nur für Erinnerungen (`USE_EXACT_ALARM`, `SCHEDULE_EXACT_ALARM` bis API 32, `RECEIVE_BOOT_COMPLETED`, zwei Receiver); Updater unverändert.
- **29.11.2026 – 1.31.10:** Drucker: „Störung“ und HMS-Codes nur noch, wenn der Drucker mit HMS-Meldung pausiert; Hinweise während eines laufenden Drucks (z. B. Kamera-Codes am H2C) werden nicht angezeigt. Fortschrittsbalken beginnt grau statt rot.
- **28.11.2026 – 1.31.9:** X20+-Frischwasserkarte mit Knopf „Aufgefüllt“.
- **27.11.2026 – 1.31.2:** Druckerkarten kompakter (Status oben rechts, online grün), Fortschrittsbalken mit fließendem Farbverlauf (seit 1.31.10 Grau → Grün); offline kein veralteter Auftrag. Online-Status braucht BambuLab Connect mit Fix für `info.connection` (PR #24).
- **27.11.2026 – 1.31.1:** 3D-Drucker als eigener Menüpunkt unten statt Startseiten-Kachel; feststehender Kopfbereich beim Scrollen.
- **27.11.2026 – 1.31.0:** BambuLab-Drucker als reine Statusanzeige mit Druckverlauf (Kachel und Detailseite).
- **18.11.2026 – 1.30.2:** Lila/Rosa durch HomePilot-Blau ersetzt, Kopplungshinweis entfernt.
- **18.11.2026 – 1.30.1:** Updater an KlimaPilot angeglichen, `REQUEST_INSTALL_PACKAGES` wieder eingetragen (ausdrückliche Nutzeranweisung). Versionen ohne Berechtigung (1.29.132, 1.30.0) mussten einmalig manuell aktualisiert werden.
- **18.11.2026 – 1.30.0:** Smartphone-Kopplung, Smartphone-Sync und neue Anmeldung aus KlimaPilot übernommen.
- **17.11.2026 – 1.29.132:** Berechtigung wegen Play Protect entfernt – Annahme war falsch, durch 1.30.1 überholt. Rückmeldung „Reinigung gestartet“ (X20+), Roidmi-Beschriftung bereinigt.
- **16.11.2026 – 1.29.126–1.29.130:** „m² bearbeitet“ (X20+), Startrückmeldung an den Reinigungszonen, X20+-Status aus `statusText`.
- **12.11.2026 – 1.29.105–1.29.121:** X20+-Detailseite, Zeitpläne und Wartung, Diagnoseschalter, Wartungs-Resets, EVE-Plus-Zeitplaneditor.
- **05.11.2026 – 1.29.83–1.29.103:** Roidmi-Steuerung und -Optionen, mehrere Updater-Versuche (`ACTION_INSTALL_PACKAGE`, MediaStore, `ACTION_VIEW`) – alle überholt durch den Referenzstand 1.30.2.
- **01.–03.11.2026 – bis 1.29.57:** Roidmi-Integration über den eigenen Adapter, ioBroker-Wiederverbindung, Hintergrundtrennung, Raumauswahl, Einstellungsseite.
- **31.10.2026:** Erste zentrale Projektdokumentation.

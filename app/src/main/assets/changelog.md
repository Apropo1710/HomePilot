# HomePilot – Änderungen

Neueste Version oben. Für jede Version braucht es hier einen Eintrag „## <Version> – <Datum>“, sonst bricht der App-Build ab.

## 1.70.1 – 01.01.2027
- Behoben: Nach einem Verbindungsabriss (z. B. Wechsel zwischen WLAN und mobilen Daten) konnte sich die App doppelt mit ioBroker verbinden. Das kostete unnötig Akku und belastete ioBroker.

## 1.70.0 – 01.01.2027
- Neu: Anmeldung am ioBroker mit Benutzer und Passwort. Damit kannst du den WebSocket-Adapter (ws.0) mit einem Passwort schützen. Die Zugangsdaten liegen verschlüsselt auf diesem Handy.
- Eintragen: Einstellungen → „ioBroker-Verbindung“ → „Benutzer und Passwort hinterlegen“.
- Verlangt ioBroker eine Anmeldung oder stimmt das Passwort nicht, fragt HomePilot nach. Ein falsches Passwort wird nicht ständig wiederholt, damit ioBroker den Benutzer nicht sperrt.
- Solange in ioBroker kein Passwort eingeschaltet ist, läuft alles wie bisher.

## 1.69.4 – 01.01.2027
- Ordnung in ioBroker: HomePilot legt seine Ordner jetzt vollständig an. Der ioBroker-Admin meldet unter „Gesundheit“ dann keine fehlenden Ordner mehr. An deinen Daten und der Bedienung ändert sich nichts.

## 1.69.3 – 31.12.2026
- Zuhause-Meldung: In einem fremden WLAN mit FRITZ!Box giltst du nicht mehr fälschlich als zu Hause. HomePilot prüft jetzt, ob dein ioBroker in diesem WLAN wirklich erreichbar ist.

## 1.69.2 – 31.12.2026
- Behoben: ioBroker konnte die Zuhause-Meldung nicht lesen. HomePilot prüft zu Hause jetzt nach, ob sie wirklich angekommen ist, und zeigt dann „Angekommen“.

## 1.69.1 – 31.12.2026
- Behoben: Die Zuhause-Meldung kam nicht bei ioBroker an (Fehler 422).

## 1.69.0 – 31.12.2026
- Neu: HomePilot meldet deinem ioBroker im Hintergrund, ob dieses Handy zu Hause im WLAN ist, unterwegs über mobile Daten. Kurze WLAN-Aussetzer unter 2 Minuten zählen nicht. Abschalten kannst du das je Handy unter Einstellungen → „Hintergrund & Zustellung“.
- Drucker-Livebild: Das Vollbild ist nicht mehr nach rechts verschoben. Zurück geht es über einen kleinen Pfeil oben links, der nach ein paar Sekunden verschwindet. Tippen aufs Bild holt ihn zurück.

## 1.68.0 – 31.12.2026
- ToDo: Ein neuer Punkt lässt sich jetzt mit einem Haken abschließen. Enter macht dasselbe, Feld und Tastatur gehen dann zu. Den nächsten Punkt legst du über „Punkt hinzufügen“ an.
- Drucker: Restmenge und Gewicht stehen nur noch bei Bambu-Rollen mit Chip. Bei anderen Rollen kann das AMS den Rest nicht messen, dort standen falsche Werte.

## 1.67.3 – 29.12.2026
- Drucker: Unter dem Fortschritt steht jetzt wie in der Bambu-App, was der Drucker gerade macht, zum Beispiel „Kalibrierung des Düsenversatzes“ oder „Düse wird aufgeheizt“.

## 1.67.2 – 29.12.2026
- Drucker-Livebild im Vollbild: Mit zwei Fingern zoomen, mit einem Finger verschieben, doppelt tippen setzt zurück.

## 1.67.1 – 29.12.2026
- Drucker: Das Livebild lässt sich über das Symbol unten rechts im Vollbild ansehen. Der Bildschirm dreht sich dabei quer, mit Zurück oder dem Symbol geht es wieder raus.

## 1.67.0 – 29.12.2026
- Drucker: Das Livebild startet erst, wenn du auf Play tippst. So läuft die Kamera nicht unnötig mit.
- Luftreiniger-Zeitpläne: Statt „Mo 04.01. überspringen“ gibt es jetzt „Nur Mo 04.01. überspringen“ und „Ganze Woche überspringen“.
- Luftreiniger: Der Hinweis „Gelten für alle Handys“ ist weg, und die Karte „Steuerung“ hat jetzt dasselbe Blau wie die anderen.

## 1.66.6 – 29.12.2026
- AMS HT: Es wird nur noch der eine echte Slot angezeigt. Vorher konnten Reste eines AMS, das vorher an dieser Stelle hing, als drei weitere Slots erscheinen.

## 1.66.5 – 29.12.2026
- Druckerseite: Das Druckerbild steht jetzt oben, die Kacheln darunter sind breiter. „Düse links“ und die zweite Düse („Düse rechts: 150°“) passen jetzt ausgeschrieben hinein.

## 1.66.4 – 29.12.2026
- AMS: Slots werden wie bei Bambu je AMS gezählt („AMS HT · Slot 1“ statt „Platz 5“).
- Filament-Kachel: Der Punkt zeigt die Farbe des Filaments, das gerade druckt.
- H2C: Statt „2. Düse“ steht jetzt „Düse links“ oder „Düse rechts“, darunter die andere Düse.

## 1.66.3 – 29.12.2026
- H2C: Die Düse zeigt jetzt die Temperatur der Düse, die gerade druckt, darunter klein die zweite Düse. Das aktive Filament wird richtig erkannt.
- Zielwerte bei Düse und Bett werden nicht mehr abgeschnitten.

## 1.66.2 – 29.12.2026
- Druckerseite: Beim H2C wird jetzt angezeigt, welches Filament gerade druckt, mit Platznummer. Antippen öffnet die Filament-Infos.
- Düse und Bett: Der Zielwert steht in einer eigenen Zeile und wird nicht mehr abgeschnitten.

## 1.66.1 – 29.12.2026
- 3D-Drucker: Keine kryptischen Fehlercodes mehr. Fehler erscheinen nur noch mit verständlichem Text und nur, solange der Drucker eingeschaltet ist.

## 1.66.0 – 29.12.2026
- Filament-Infos: Bei Bambu-Filament stehen jetzt die Original-Farbnamen wie in der Bambu-App, zum Beispiel „Mistelzweig-Grün“, dazu die genaue Sorte (Basic, Matte, Silk …). Die Farbliste holt HomePilot direkt von Bambu Lab und frischt sie einmal pro Woche auf.

## 1.65.0 – 29.12.2026
- 3D-Drucker: Tippst du auf einer Druckerseite unten noch mal auf „3D-Drucker“, kommst du zurück zur Übersicht aller Drucker.
- Tippst du ein Filament im AMS an, öffnen sich seine Infos: Farbe, Sorte, Düsen- und Betttemperatur, Restmenge, Gewicht und Trocknung, soweit der Drucker sie meldet.
- Ein abgestecktes AMS verschwindet jetzt auch in der App, ohne dass du HomePilot neu starten musst.

## 1.64.2 – 28.12.2026
- Kamera beim H2C und X1C: Der Drucker schickt eine Zeile, über die der Videoplayer stolperte („Malformed SDP line“). HomePilot korrigiert sie jetzt vorher, damit das Bild kommen kann.

## 1.64.1 – 28.12.2026
- Kamera beim H2C und X1C: HomePilot probiert jetzt zwei Verbindungsarten nacheinander. Klappt keine, steht dort in weißer Schrift, woran es lag – davon bitte ein Bildschirmfoto schicken.

## 1.64.0 – 28.12.2026
- 3D-Drucker: Tippst du auf einen Drucker, öffnet sich seine eigene Seite. Dort siehst du Auftrag, Fortschritt, Düse, Bett, Kammer und das aktive Filament.
- Die AMS-Einheiten zeigen jeden Platz mit Farbe, Material und Restmenge, dazu die Luftfeuchte. Der Platz, der gerade druckt, ist grün umrandet.
- Steuerung: Kammerlicht, Tempo, Lüfter und Zieltemperaturen von Düse und Bett. Ein Druck lässt sich pausieren, fortsetzen und nach einer Rückfrage abbrechen.
- Live-Kamera direkt auf der Druckerseite. Der Zugangscode kommt aus dem BambuLab-Adapter, du musst nichts eintippen. Gibt der Drucker den Videostream nicht frei, steht dort ein Hinweis.
- Druckerbild: Bild antippen und ein Foto oder Bild aus der Galerie wählen. Es wird im ioBroker gespeichert und ist auf allen Handys zu sehen, auch nach einem Handywechsel.

## 1.63.0 – 28.12.2026
- Neu: Zeitpläne für den Luftreiniger, auf seiner Seite unter „Zeitpläne“. Du legst fest, von wann bis wann er aus ist oder in welchem Modus er läuft und was danach gilt.
- Wiederholung einmalig, jede Woche oder alle 2, 3 oder 4 Wochen ab einem Datum. Darunter stehen die nächsten Termine. Einzelne Termine lassen sich überspringen.
- Vorlage „Nachtschicht-Plan“: alle 3 Wochen, Dienstag bis Samstag tagsüber im Schlafmodus, danach Auto. Die Uhrzeiten passt du an.
- Geschaltet wird vom ioBroker, auch wenn kein Handy zu Hause ist. Dafür muss dort einmal das Skript „luftreiniger-zeitplan“ eingerichtet werden.

## 1.62.3 – 27.12.2026
- Die Fotos der Saugroboter, des Mähroboters und des Luftreinigers sind jetzt fest in der App. Sie sind sofort da und fehlen nicht mehr, auch ohne Internet.
- Das Foto des Luftreinigers sitzt mittig und ist etwas kleiner, passend zu den Robotern.
- Energie-Kachel: Beim Hausakku steht „Akku · leer“ statt „Akku · Akku leer“.

## 1.62.2 – 27.12.2026
- Startseite: Die Kachel des Luftreinigers hat jetzt ein Produktfoto wie die Roboter.
- Nach einem HomePilot-Update kommt keine Push-Nachricht mehr. Nur wenn das Update fehlschlägt, meldet sich HomePilot weiterhin.

## 1.62.1 – 27.12.2026
- Der Luftreiniger ist jetzt ein normales Gerät: Er steht in seinem Raum, bei den Geräten und in den Raumeinstellungen. Raum und Name änderst du wie überall mit dem Stift. Die eigene Kachel „Raum“ auf seiner Seite ist weg.
- Der Luftreiniger wird beim Verbinden automatisch gefunden und lässt sich als Favorit markieren oder ausblenden.
- Gerätesuche: Gibt es nichts Neues, steht dort nur noch „Keine neuen Geräte gefunden.“ statt einer Meldung nur zu Tuya oder Hue.
- Wird ein Raum umbenannt, bleiben seine Geräte auch nach dem nächsten Start in diesem Raum.

## 1.62.0 – 27.12.2026
- Neu: Luftreiniger. Die Kachel auf der Startseite zeigt an oder aus, den Modus und den Feinstaubwert, mit Schalter direkt auf der Kachel. Antippen öffnet die Seite mit Modus, Timer, Filtern und weiteren Einstellungen.
- Luftreiniger per Sprache: „Luftreiniger an“, „Luftreiniger auf Turbo“, „Luftreiniger Timer 3 Stunden“, „Wie ist die Luft?“.
- Neue Push-Nachricht, wenn ein Filter gereinigt oder gewechselt werden muss. Abschaltbar in den Push-Einstellungen.
- Energiefluss: Ist der Hausakku bei 100 %, steht dort „voll“ statt „ruht“. Auch die Sprachantwort sagt „voll“.

## 1.61.0 – 26.12.2026
- 3D-Drucker: Wird ein Druck nicht heute fertig, steht der Tag dabei: „Fertig morgen 07:29“, „Fertig übermorgen 07:29“, danach mit Wochentag und Datum. Auch die Sprachantwort nennt den Tag.
- 3D-Drucker: Modellnamen mit Apostroph werden richtig angezeigt, auch im Druckverlauf. Der Trennpunkt steht nicht mehr am Anfang einer Zeile.
- Energiefluss: Ist der Hausakku leer, steht dort „leer“ statt „ruht“. Die 1 %, die SENEC immer übrig lässt, zählen als leer. Auch die Sprachantwort sagt „leer“.

## 1.60.0 – 26.12.2026
- ToDo per Sprache: „Vormittag“, „nachmittags“, „abends“ und so weiter landen nicht mehr im Namen, sondern bestimmen die Uhrzeit mit („7 Uhr abends“ ist 19:00).
- Groß- und Kleinschreibung bleibt erhalten, auch bei Punkten, die du zu einem ToDo hinzufügst.
- Beim Ansagen eines ToDos darfst du Pausen machen: HomePilot hört weiter zu, bis etwa 3 Sekunden nichts mehr kommt. Antippen der Leiste beendet sofort. Andere Befehle wie „Licht an“ reagieren so schnell wie bisher.
- Fehlt der Inhalt, z. B. bei „Neue ToDo für morgen 10 Uhr“, fragt HomePilot „Wofür ist das ToDo?“ und trägt erst dann etwas ein.
- Nach dem Eintragen liest HomePilot zur Bestätigung vor, was eingetragen wurde.

## 1.59.0 – 23.12.2026
- Saugroboter: Solange der X20+ oder der EVE Plus arbeitet, ist der Start-Knopf blass und lässt sich nicht antippen. Bei „Pausiert“ geht Fortsetzen wie gewohnt.
- Nachrichten von Waschmaschine, Trockner und anderen Geräten: Hinter der Uhrzeit steht jetzt „Uhr“, z. B. „Seit 13:38 Uhr.“
- Stimme: Jede Stimme steht nur noch einmal in der Liste. Gibt es sie auch in besserer Qualität über das Internet, schaltest du das direkt bei der Stimme ein. Bei „Standard des Handys“ steht, welche Stimme das gerade ist – wenn das Handy es verrät.

## 1.58.1 – 20.12.2026
- Saugroboter und Mäher: Kommt nach einem Befehl nicht gleich eine Bestätigung, wird die Meldung nicht mehr nach 45 Sekunden rot. Sie bleibt gelb („prüfe weiter …“), und HomePilot sieht noch 3 Minuten lang nach.
- Läuft das Gerät danach doch, wird die Meldung grün – auch wenn sie schon rot war.

## 1.58.0 – 19.12.2026
- Updates installieren sich jetzt auf eine neue Art: Die Frage nach „Apps unbekannter Herkunft“ sollte nicht mehr bei jedem Update kommen. Nur die Prüfung durch Google Play Protect bleibt.
- HomePilot schließt sich beim Update kurz. Danach kommt die Nachricht „HomePilot wurde aktualisiert“, und wo das Handy es erlaubt, öffnet sich die App von selbst wieder.
- Dieses eine Update kommt noch auf dem alten Weg, ab dem nächsten gilt der neue.

## 1.57.0 – 19.12.2026
- Einstellungen: Neuer Bereich „Hintergrund & Zustellung“. Hier steht jetzt alles, was HomePilot braucht, damit Nachrichten und Erinnerungen ankommen: Benachrichtigungen, Kanäle, Hintergrunddienst, pünktliche Zustellung, Akku, Autostart und die Test-Nachricht.
- Stimmt dort etwas nicht, wird der Bereich rot und zeigt, wie viele Einstellungen zu prüfen sind.
- „Energiesparen“ ist darin aufgegangen, „Push-Nachrichten“ enthält nur noch die Schalter.

## 1.56.0 – 19.12.2026
- „Smartphones koppeln“ zeigt jetzt die gekoppelten Handys mit ihrem Namen an. Einzelne Kopplungen lassen sich mit „Entfernen“ (mit Rückfrage) lösen.
- Der Name kommt vom anderen Handy selbst: Jedes Handy schickt seinen Namen beim Abgleich mit. Bisher wurde ein falscher Name gespeichert („HomePilot-Gerät“ oder der eigene Name) – bestehende Kopplungen werden automatisch richtig, neu koppeln ist nicht nötig. Dafür müssen beide Handys diese Version haben.
- „Name dieses Geräts“ wird gespeichert und ist anfangs der Name des Handys aus den Android-Einstellungen.

## 1.55.2 – 19.12.2026
- Handywechsel: Bei einer Datenübertragung auf ein neues Handy (z. B. Xiaomi-Datenübertragung) oder beim Wiederherstellen eines Backups nimmt HomePilot jetzt Einstellungen, Konten, Räume, Geräte und ToDos mit. Nicht übertragen werden das ioBroker-Passwort und die Kopplung mit anderen Handys – beides richtest du auf dem neuen Handy einmal neu ein. Wirkt ab der nächsten Übertragung, die von dieser Version aus gemacht wird.

## 1.55.1 – 11.12.2026
- Energieseite: „1 Gerät verbraucht gerade Strom“ statt „1 verbrauchen“, und der Hinweis heißt jetzt „Antippen: messbare Geräte, die gerade Strom verbrauchen“.

## 1.55.0 – 11.12.2026
- Hausakku (SENEC) in HomePilot: Die Energie-Kachel auf der Startseite zeigt PV, Akku, Haus und Netz auf einen Blick.
- Die Energieseite zeigt oben den Energiefluss (PV, Netz, Akku, Haus) und die Tageswerte aus dem SENEC-Portal.
- „Aktuelle Gesamtleistung“ ist jetzt der echte Hausverbrauch. Neu ist die Zeile „Nicht zugeordnet“: alles, was keine eigene Messung hat.
- Neue Seite „Hausakku“ (Akku im Energiefluss antippen oder „Öffne Hausakku“): Ladestand, Temperatur, Gesundheit, Ladezyklen und Zellspannungen.
- Sprache: „Wie voll ist der Akku?“, „Was erzeugt die PV?“, „Speisen wir ein?“, „Wie viel haben wir heute erzeugt?“.
- Neue Push-Nachrichten „Hausakku & Sonne“ (Standard aus): Akku voll, Strom-Überschuss und auf Wunsch morgens die Sonnenprognose. Der Überschuss wird erst gemeldet, wenn er eine Weile anhält und laut Wetterprognose die Sonne noch bleibt; Schwelle und Dauer stellen Admins unter System → „Strom-Überschuss“ ein.

## 1.54.0 – 10.12.2026
- Einstellungen neu sortiert: „Mein Konto“, „App“ (gilt nur auf diesem Handy: Darstellung, Push-Nachrichten, Stimme, Energiesparen), „System“ (nur Admins, gilt für alle Handys) und „Über HomePilot“ mit Update und Changelog.
- Die Heizungsfreigabe steht jetzt bei jeder Person unter System → „Benutzer & Rechte“. Die Stimme ist von „Sprachbefehle“ nach App → „Stimme“ umgezogen.
- Diagnosetexte nur noch für Admins.
- Dark Mode: graue Hinweistexte sind wieder lesbar. Schalter sind überall blau statt lila.

## 1.53.0 – 10.12.2026
- Einstellungen: Geräte-Einstellungen, Wetter-Ort und die ioBroker-Serveradresse sehen nur noch Admins. Schriftgröße, eigenes Passwort, Push-Nachrichten und Stimme kann weiterhin jeder selbst einstellen.

## 1.52.0 – 10.12.2026
- Stimme wählbar: unter Mehr → Sprachbefehle → „Stimme“ alle deutschen Stimmen des Handys zum Probehören, dazu Tempo und Tonhöhe. Gilt nur für dieses Handy. HomePilot spricht jetzt etwas flotter.
- Licht per Sprache: nur „Licht an“ schaltet das Wohnzimmer (Raum unter Sprachbefehle änderbar). „Wohnzimmerlicht“ zusammengeschrieben wird erkannt, „3 mal heller“ geht mehrere Schritte.
- Fertig-Nachrichten für Waschmaschine, Trockner und Drucker ersetzen eine noch nicht gelesene Nachricht nicht mehr, sondern nehmen deren Geräte mit („Waschmaschine und A1 Mini sind fertig“). Lange Nachrichten lassen sich aufklappen.

## 1.51.0 – 10.12.2026
- Saugroboter per Sprache: „unten“ ist der X20+, „oben“ der EVE Plus („Oben saugen“, „Unten wischen“).
- Die Reinigungsart kommt aus dem Satz: saugen, wischen/putzen, saugen und wischen, „erst saugen, dann wischen“. Der EVE Plus kann nur saugen oder wischen.
- Bei einem Raum („Küche saugen“) nimmt HomePilot den Roboter, der den Raum kennt. Kennen ihn beide, fragt HomePilot nach – einfach „oben“ oder „unten“ antworten.

## 1.50.0 – 10.12.2026
- ToDos können jetzt Punkte haben (z. B. Einkaufen: Milch, Butter). Abhaken direkt auf der Kachel; sind alle Punkte erledigt, fragt HomePilot, ob das ToDo erledigt ist.
- Per Sprache Punkte zu einem vorhandenen ToDo hinzufügen: „Zum Einkauf noch Milch“. Ein Wort reicht; passen zwei ToDos, fragt HomePilot nach.
- Rückfragen (welches ToDo, FRITZ!Box-Neustart) liest HomePilot vor und hört danach von selbst zu – einfach antworten.
- Licht per Sprache: Lampen gehen mit der eingestellten „Helligkeit beim Einschalten“ an. „Dunkler“/„heller“ ändern in vernünftigen Schritten und gehen nie unter 10 %.
- Die „Helligkeit beim Einschalten“ gilt jetzt auf allen Handys gleich.
- „Das habe ich nicht verstanden“ wird jetzt vorgelesen. Mehr Wörter fürs Wetter, z. B. „Wird es morgen regnen?“.
- Für Admins: Liste „Nicht verstanden“ auf der Seite Sprachbefehle, zum Teilen und Leeren.
- Die Einträge unter „Mehr“ lassen sich per Gedrückthalten und Ziehen sortieren.

## 1.49.0 – 10.12.2026
- Neue Seite „Sprachbefehle“ unter „Mehr“: Erklärung und alle Befehle mit Beispielen. „Hilfe“ per Sprache öffnet sie.
- ToDos per Sprache: Uhrzeit geht jetzt auch ohne „um“, z. B. „morgen 18 Uhr“ oder „18:30“.
- Fernbedienung: Scrollt man im Display bis ans Ende, bleibt die Seite stehen. Oben gibt es jetzt den Pfeil „im Display zurück“ und die Power-Taste (alles aus).
- Fernbedienung, Ansicht „Tasten“: Die Tasten stehen jetzt immer da, auch wenn alles aus ist, mit Power-Taste.

## 1.48.0 – 10.12.2026
- „Mehr“ sehen jetzt alle. Nur die Heizung darin ist am Anfang für Admins; unter Einstellungen → „Heizung“ legt ein Admin fest, wer sie sieht.
- Neu: Sprachsteuerung. Oben rechts auf das Mikrofon tippen oder das neue Widget „HomePilot Sprache“ auf den Startbildschirm legen. HomePilot hört nur zu, wenn du tippst.
- Was geht, zum Beispiel: „Wand blau“, „Wohnzimmer Licht aus“, „Schrank 50 Prozent“, „ToDo Müll rausbringen morgen 18 Uhr dringend“, „Was steht auf meiner Liste?“, „Müll rausbringen erledigt“, „Wie lange druckt der X1C noch?“, „Welche Lichter sind an?“, „Wie viel Strom gerade?“, „Verpasste Anrufe?“, „Wetter morgen?“, „X20 zur Station“, „Küche saugen“, „Fernsehen starten“, „Lauter“, „Gästewlan an“, „Öffne ToDo“. „Hilfe“ zeigt Beispiele.
- Antworten auf Fragen liest HomePilot vor, alles andere steht nur kurz unten. Vor dem FRITZ!Box-Neustart kommt eine Sicherheitsfrage.
- ToDos per Sprache mit Uhrzeit bekommen automatisch eine Erinnerung zur Fälligkeit.

## 1.47.0 – 10.12.2026
- Neuer Menüpunkt „Mehr“ unten (statt „Einstellungen“). Darin: Fernbedienung, Heizung und Einstellungen. Wer „Mehr“ sieht, legt ein Admin unter Einstellungen → „Menü „Mehr““ fest; am Anfang nur Admins. Alle anderen haben unten weiter „Einstellungen“.
- Fernbedienung (Sofabaton): wahlweise als Bild der Fernbedienung mit echten Tasten oder als einfache Knöpfe. Oben im Display stehen die Aktivitäten und die Favoriten der laufenden Aktivität zum Durchscrollen. Alle übrigen Geräte und Befehle liegen unter „Alle Geräte und Befehle“, mit Suche.
- Heizung: Betriebsart und Komfortstufe der Fußbodenheizung anzeigen und ändern.
- 3D-Drucker: „Noch“ und „Fertig“ großgeschrieben, Schichtangabe mit „·“ abgetrennt.
- Update-Kachel: Hinweistext unter dem Schalter entfernt.

## 1.46.1 – 08.12.2026
- Tuya-Lichter wie der LED-Strip haben jetzt auch einen Helligkeitsschieber, wie bei Hue.

## 1.46.0 – 08.12.2026
- Tuya-Lichter wie LED-Strips: Die Gerätesuche erkennt sie als Licht. Unter „Erweitern“ gibt es dieselbe Farbauswahl wie bei Hue: Warmweiß, Weiß, Kaltweiß, Rot, Orange, Gelb, Grün, Türkis, Blau, Violett, Pink. Eine ausgeschaltete Lampe geht mit der Farbe an.

## 1.45.3 – 08.12.2026
- Fehler behoben: Übernommene Tuya-Geräte (z. B. der Brunnen) verschwanden nach ein paar Minuten wieder und tauchten in der Gerätesuche erneut auf. HomePilot merkt sie sich jetzt dauerhaft, auch für die anderen Handys. Bereits übernommene Geräte mit Namen oder Raum werden automatisch wiederhergestellt.

## 1.45.2 – 08.12.2026
- Jede Seite öffnet jetzt oben, statt an der Stelle, an der du auf der vorherigen Seite warst.
- Gerätesuche Tuya: Geräte heißen so wie im Tuya-Adapter (z. B. „Brunnen“ statt „switch_1“). Einstellungen des Adapters wie „Do not connect locally“ werden nicht mehr als Gerät angeboten.

## 1.45.1 – 08.12.2026
- Gäste-WLAN: Name und Passwort für den QR-Code trägt jetzt nur ein Admin ein, unter Einstellungen → „FRITZ!Box“. Sie gelten automatisch für alle Handys, deine Frau sieht den QR-Code also ohne eigenes Eintragen. Bereits eingetragene Daten werden übernommen.

## 1.45.0 – 08.12.2026
- FRITZ!Box: Gäste-WLAN per Schalter ein- und ausschalten. Ist es an, zeigt HomePilot einen QR-Code, mit dem sich Gäste per Kamera verbinden. WLAN-Name und Passwort trägst du einmal ein, weil der FRITZ!Box-Adapter sie nicht liefert.
- Push-Nachrichten: Ein VPN (z. B. WireGuard nach Hause) zählt nicht mehr als „zu Hause“. Nur das echte Heim-WLAN gilt.

## 1.44.2 – 08.12.2026
- Weniger Akkuverbrauch: Wenn du HomePilot verlässt, trennt die App ihre Verbindung zu ioBroker schon nach 1 Minute statt erst nach 30. Beim Öffnen verbindet sie sich sofort wieder. Push-Nachrichten kommen weiter über den sparsamen Hintergrunddienst. Die Einstellung „Verbindung im Hintergrund“ entfällt deshalb.
- Der Hintergrunddienst versucht nur noch im Heimnetz, ioBroker zu erreichen, nicht mehr in fremden WLANs.

## 1.44.1 – 08.12.2026
- Hintergrunddienst spart Akku: Er prüft die Verbindung zu ioBroker nur noch einmal pro Minute statt alle 5 Sekunden. Meldungen kommen trotzdem sofort.
- Auch der Schalter in der Update-Kachel ist jetzt kleiner.

## 1.44.0 – 08.12.2026
- Schiebeschalter in der ganzen App etwas kleiner.
- FRITZ!Box-Anrufliste: alle Anrufe direkt untereinander, ohne eigenen Scrollbereich. Nummer und Dauer werden nicht mehr abgeschnitten, die Dauer steht kurz da (z. B. „3 Min.“).
- Push-Nachrichten → Einrichtung gilt jetzt für alle Nachrichten: eine Zeile für alle Kanäle (nennt ausgeschaltete), neu der Zustand des Hintergrunddienstes, nur noch kurze Statuszeilen. Der Test heißt jetzt „Test-Nachricht“.

## 1.43.1 – 08.12.2026
- Push-Nachrichten in den Einstellungen aufgeräumt: nur noch die Schalter, ohne Erklärtexte.

## 1.43.0 – 08.12.2026
- Neuer Bereich „Push-Nachrichten“ in den Einstellungen (ersetzt „Erinnerungen“). Mit einem Hauptschalter und einem Schalter pro Art: ToDo-Erinnerungen, Wassermelder, Waschmaschine & Co. Das gilt nur für dieses Handy.
- Waschmaschine & Co.: Wenn ein Gerät aus dem Device-Reminder fertig wird, während du weg bist, kommt beim Heimkommen ins WLAN genau eine Nachricht, auch wenn mehrere Wäschen fertig sind. Mit „Auch wenn ich zu Hause bin“ kommt sie sofort. Jedes Gerät lässt sich einzeln abschalten.
- Wassermelder: Die Nachricht kommt jetzt auch, wenn HomePilot geschlossen ist, solange du im WLAN zu Hause bist.
- Dafür läuft HomePilot im Hintergrund und zeigt eine kleine dauerhafte Anzeige. Sind Wassermelder und Waschmaschine ausgeschaltet, läuft nichts im Hintergrund.
- Neue Icons für Nachrichten: das HomePilot-Haus in der Statusleiste, in der Nachricht das Logo mit Glocke (ToDo), Tropfen (Wasser) oder Waschmaschine.

## 1.42.0 – 08.12.2026
- Neue Kachel „FRITZ!Box“ auf der Startseite. Dahinter die Anrufliste: neueste Anrufe oben, im Fenster etwa die letzten 10, ältere per Scrollen. Neue verpasste Anrufe sind rot umrandet und mit „NEU“ markiert, die Kachel zählt sie. „Neu“ gilt pro Handy: Sobald du die Anrufliste geöffnet hast, sind sie gesehen.
- FRITZ!Box neu starten: Knopf auf der FRITZ!Box-Seite, mit Sicherheitsfrage vorher.
- Energie: „Aktuelle Gesamtleistung“ antippen zeigt nur die Geräte, die gerade Strom verbrauchen (ab 2 W), sortierbar nach Verbrauch oder Name. Unten steht, wie viel die Geräte im Standby zusammen ziehen.
- Der Schalter „Beim App-Start nach Updates suchen“ steht jetzt direkt in der Update-Kachel unten in den Einstellungen.

## 1.41.0 – 07.12.2026
- Einstellungen → App-Einstellungen: neuer Schalter „Beim App-Start nach Updates suchen“. Ist er aus, erscheint beim Start kein Update-Hinweis mehr. Die Update-Kachel unten in den Einstellungen zeigt ein neues Update trotzdem sofort an. Der Schalter gilt nur für dieses Handy.
- 3D-Drucker: Bei vielen Schichten („Schicht 1031/1262“) rutscht die Schichtangabe in die nächste Zeile, die Fertig-Uhrzeit wird nicht mehr abgeschnitten.

## 1.40.0 – 06.12.2026
- Einstellungen: Die Update-Kachel steht jetzt ganz unten in den Einstellungen und ist immer sichtbar, ohne erst „App-Einstellungen“ aufzuklappen.
- 3D-Drucker: Vorschaubild antippen öffnet es groß. Dort kannst du mit zwei Fingern zoomen und das Bild verschieben, Doppeltippen setzt den Zoom zurück.
- 3D-Drucker: Beim A1 Mini steht keine falsche „Kammer 5 °C“ mehr, der X1C zeigt seine echte Kammertemperatur. Bei eigenen Modellen erscheint kein „Auf MakerWorld suchen“ mehr. Dafür braucht es den aktuellen Adapter BambuLab Connect.

## 1.39.1 – 05.12.2026
- X20+: Nach einem Reset in der Wartungskachel steht kurz „wird zurückgesetzt …“, und nach wenigen Sekunden erscheinen die 100 %. Bisher dauerte das bis zu 10 Minuten. Dafür braucht es den Roidmi-Adapter ab 0.1.93.

## 1.39.0 – 05.12.2026
- X20+: In der Wartungskachel kannst du jetzt die Selbstreinigung der Station starten. Vorher fragt die App nach und zeigt die Schritte. Das geht nur, wenn der Roboter in der Station steht.
- X20+: Die Wartungskachel zeigt, wann die letzte Selbstreinigung war, auch wenn du sie in der Xiaomi-App gestartet hast. Dafür braucht es den Roidmi-Adapter ab 0.1.92.

## 1.38.2 – 04.12.2026
- ToDos: Statt des Kreises gibt es jetzt einen Haken zum Abhaken. Vor dem Abhaken (und vor dem Wiederöffnen) kommt eine kurze Sicherheitsfrage.

## 1.38.1 – 03.12.2026
- Stern direkt auf jeder Gerätekarte im Raum: antippen, und das Gerät ist in den Favoriten (gefüllter Stern) oder wieder draußen (leerer Stern).

## 1.38.0 – 03.12.2026
- Favoriten zeigen dieselben Karten wie im Raum: Lampen mit Helligkeit und Lichtfarbe, Steckdosen mit Leistung. Sortiert wird durch Gedrückthalten und Ziehen, die Pfeile sind weg.
- X20+ Frischwasser: Die Hinweise „Verbrauch … gelernt“ und „Zuletzt aufgefüllt“ sind entfernt.

## 1.37.1 – 02.12.2026
- Saugroboter: Die Rückmeldung nach Start, Pause oder Station wechselt jetzt nach wenigen Sekunden auf grün statt erst nach bis zu einer Minute (zusammen mit dem Roidmi-Adapter 0.1.84).

## 1.37.0 – 02.12.2026
- Saugroboter und Mäher: Nach Start, Pause, Stop oder Laden siehst du jetzt, ob das Gerät wirklich reagiert hat – erst gelb „gesendet“, dann grün (z. B. „Reinigung läuft“) oder rot, wenn nichts passiert.
- Roidmi: „Reinigung gestartet“ erscheint bei der Raumreinigung erst, wenn der Roboter wirklich losreinigt.
- ToDos: „Erneut“-Erinnerung steht in einer eigenen Zeile und bricht nicht mehr mitten im Datum um. Termine im laufenden Jahr ohne Jahreszahl.

## 1.36.2 – 01.12.2026
- Updates brauchen keine GitHub-Anmeldung mehr. Die App sucht beim Start und in den Einstellungen von selbst nach neuen Versionen.

## 1.36.1 – 01.12.2026
- ToDos werden auf einer eigenen Seite statt in einem kleinen Fenster angelegt und bearbeitet. Mehr Platz bei offener Tastatur, „Speichern“ steht immer oben.

## 1.36.0 – 01.12.2026
- Beim Verlassen der App mit der Zurück-Taste bzw. -Geste auf der Startseite kommt eine Sicherheitsfrage.
- 3D-Drucker: Der Druckverlauf ist in der Höhe begrenzt und lässt sich darin scrollen.
- 3D-Drucker: Vorschaubild des Modells beim laufenden Druck und im Verlauf. Bei Modellen von MakerWorld gibt es einen Link zum Modell (H2C, X1C) bzw. eine MakerWorld-Suche (A1 Mini). Dafür wird BambuLab Connect mit Vorschaubild benötigt.
- „Zu Einstellungen“ im Update-Hinweis öffnet direkt die Update-Kachel.
- Neu: dieser Changelog in den App-Einstellungen.

## 1.35.1 – 30.11.2026
- Dialoge lassen sich bei offener Tastatur vollständig bedienen, „Speichern“ wird nicht mehr verdeckt.
- Dialoge verschwinden nicht mehr hinter der Android-Navigationsleiste.

## 1.35.0 – 30.11.2026
- ToDos: mehrere Erinnerungen pro ToDo (z. B. 1 Tag und 15 Minuten vorher).
- Dringlichkeit im ToDo-Dialog wird nicht mehr abgeschnitten.

## 1.34.0 – 30.11.2026
- Neuer Bereich „Erinnerungen“ in den Einstellungen: prüft, ob Benachrichtigungen und pünktliche Erinnerungen erlaubt sind, mit Test-Erinnerung.

## 1.33.0 – 30.11.2026
- ToDos pro Benutzer und gemeinsame ToDos für alle, abgeglichen über ioBroker und gekoppelte Smartphones.
- Energie ist jetzt eine Kachel auf der Startseite statt eines Menüpunkts unten.

## 1.32.0 – 30.11.2026
- Neu: ToDo-Liste mit Dringlichkeit, Fälligkeit, Sortierung und Erinnerungen (in der App und als Benachrichtigung).

## 1.31.11 – 29.11.2026
- Kacheln lassen sich überall gleich umsortieren: gedrückt halten und ziehen.

## 1.31.10 – 29.11.2026
- 3D-Drucker: „Störung“ erscheint nur noch, wenn der Drucker wirklich angehalten hat. Der Fortschrittsbalken beginnt grau.

## 1.31.9 – 28.11.2026
- Xiaomi X20+: Knopf „Aufgefüllt“ auf der Frischwasser-Karte.

## 1.31.3 – 1.31.8 – 27./28.11.2026
- Hue-Lampen: Farbe über ein Auswahlmenü (Warmweiß, Weiß, Kaltweiß, Rot, Blau …), der Knopf zeigt die aktuelle Lichtfarbe. Regler nur noch für die Helligkeit.
- Geräte ohne Raum werden angezeigt, jede Raumkachel hat einen Bearbeiten-Stift.

## 1.31.2 – 27.11.2026
- 3D-Drucker: kompaktere Karten mit Fortschrittsbalken im Farbverlauf.

## 1.31.1 – 27.11.2026
- 3D-Drucker als eigener Menüpunkt unten. Der Kopfbereich bleibt beim Scrollen oben stehen.

## 1.31.0 – 27.11.2026
- Neu: BambuLab-Drucker als Statusanzeige mit Druckverlauf.

## 1.30.2 – 18.11.2026
- Lila und Rosa durch das HomePilot-Blau ersetzt.

## 1.30.1 – 18.11.2026
- Update aus der App heraus öffnet wieder die Installation.

## 1.30.0 – 18.11.2026
- Smartphones koppeln und Konten, Räume, Geräte und Profile zwischen ihnen abgleichen, neue Anmeldung mit HomePilot-Konten.

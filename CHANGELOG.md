# Änderungen

Was sich von Version zu Version an VFS ändert. VFS zeigt diese Datei auf der Seite
„Änderungen“ an, und der Build nimmt den Abschnitt einer Version als Text für das
GitHub-Release.

Neue Einträge kommen mit jedem Pull Request unter „Unveröffentlicht“. Für ein Release
wird daraus `## X.Y.Z – JJJJ-MM-TT`, darüber ein neues, leeres „Unveröffentlicht“; der
Merge auf main baut dann das Release `vX.Y.Z` samt Tag.

## Unveröffentlicht

### Neu

- **Meine Wünsche** (im Menü, angemeldet): alles, was man mit „👎 Das ist doof“ abgeschickt hat, mit Datum,
  dem ganzen Text und dem Stand aus Vikunja (offen, ✅ erledigt, gelöscht). Admins sehen auf Wunsch die
  Wünsche aller Benutzer. Für den Stand braucht der Vikunja-Token zusätzlich das Recht „Tasks → read_one“.

### Geändert

- **Abmelden** führt jetzt auf die Startseite statt auf die Anmeldeseite. Dort kann man ohne Anmeldung
  weiter lesen.

## 1.2.2 – 2026-12-20

KI-Vorschläge lassen sich jetzt am großen Einzelbild prüfen, und die Administration ist ein normaler Menüpunkt.

### Neu

- **Einzelbild in den KI-Vorschlägen:** Beim Prüfen eines Vorschlags (und in „Geprüft“, „Gesendet“, „Mit Gesicht“
  und „Gesperrt“) öffnet 🔍 auf einer Kachel oder ein Doppelklick das Bild groß. Mit ← → blättert man durch die
  Kacheln, mit der Leertaste oder dem Knopf unten setzt oder nimmt man das Häkchen; die Kacheln dahinter
  zeigen es gleich mit.

### Geändert

- **Administration im Menü:** „Administration“ ist jetzt ein normaler Menüpunkt (mit Zahnrad) wie die anderen
  Seiten, statt eines kleinen Links unten im Menü. Sichtbar weiterhin nur für Admins.

## 1.2.1 – 2026-12-19

Vikunja lässt sich wieder zuverlässig einrichten: VFS sagt jetzt genau, was nicht passt.

### Behoben

- **Vikunja einrichten:** Vikunja meldet einen gültigen Token ohne das nötige Recht genauso wie einen falschen
  („ungültig oder abgelaufen“). „Verbindung testen“ prüft jetzt erst den Token selbst und sagt dann, welches
  Recht fehlt (Projects → read_one, Tasks → create). Ins Feld „Projekt“ darf man einfach die Adresse des
  Projekts aus dem Browser einfügen: Aus `…/projects/15/61` wird 15 (die 61 ist nur die Ansicht), die
  Vikunja-Adresse kommt gleich mit. Der Browser setzt in die Felder für Token und KI-Schlüssel kein
  gespeichertes Passwort mehr ein; beginnt ein Token nicht mit „tk_“, weist VFS darauf hin.

## 1.2.0 – 2026-12-18

Hilfe und Wünsche direkt aus VFS, ein Netzlaufwerk auf mehreren Rechnern, Administration im Menü
und VFS nur noch aus dem Heimnetz erreichbar.

### Neu

- **„❓ Wie geht das?“** oben rechts: Hilfe zu allem, was VFS kann, mit Suche. Zuerst stehen die Themen
  zur Seite, auf der man gerade ist.
- **„👎 Das ist doof“** oben rechts: kurz aufschreiben, was stört oder fehlt. Der Wunsch landet als
  Aufgabe in Vikunja, mit Seite, Name und VFS-Version. Wohin, trägt ein Admin unter „⚙ Administration“ →
  „💡 Wünsche (Vikunja)“ ein (Adresse, Projekt, API-Token, mit „Verbindung testen“). Der Token bleibt nur
  in der lokalen Datenbank und wird nie wieder angezeigt.
- **Mehrere Rechner, ein Netzlaufwerk:** Mit „Mit anderen Rechnern abgleichen“ im Dialog eines Dateisystems
  (✎ oder +) gelten Tags, Bewertungen, KI-Sperren, Gesichter und KI-Vorschläge auf jedem Rechner, auf dem
  VFS das Laufwerk kennt. Dafür schreibt jeder Rechner nur seine Änderungen in eine eigene kleine Datei im
  versteckten Ordner `.vfs` des Laufwerks, die anderen übernehmen sie in ihre Datenbank. Was alle gelesen
  haben, fliegt wieder raus. Wer zuletzt geändert hat, gewinnt. Ein Rechner, der neu dazukommt, bekommt
  einmal den vollständigen Stand der anderen, und beide Stände werden zusammengeführt. Auf dem zweiten
  Rechner reicht es, das Laufwerk aufzunehmen: Liegt dort schon `.vfs`, ist der Abgleich gleich an.
  Benutzer erkennt VFS am Login (z. B. dasselbe Google-Konto auf allen Rechnern).
- **⚙ Administration** (unten im Menü, nur für Admins): Reiter „👥 Benutzer“ mit allen Benutzern (sperren,
  entsperren, Rolle Admin oder Benutzer) und „🔑 Anmeldung (OAuth-Provider)“ mit Google, GitHub, GitLab,
  Microsoft und weiteren: Status, Client-ID und Herkunft sehen, Client-ID und Secret eintragen, ändern oder
  entfernen. Beides kommt aus witch-auth. In der Windows-App landen eingetragene Provider in
  `%USERPROFILE%\.vfs\config\oauth-credentials.properties` (nie in git) und reichen auch ohne eingebauten
  Login zum Starten.

### Geändert

- **Updates nur für Admins:** Den Menüpunkt „Updates“ der Windows-App, die Seite dazu und den Hinweis auf ein
  neues Update unter „Änderungen“ sehen nur noch Admins.
- **Nur aus dem Heimnetz erreichbar:** VFS antwortet nur noch, wenn es über eine interne Adresse aufgerufen
  wird (etwa `spiekeroog.fritz.box` oder `192.168.178.x`) und die Verbindung aus dem Heimnetz kommt. Von außen,
  etwa über `computer.segieth.cologne`, gibt es „Kein Zugriff“, auch nicht mit Anmeldung. Weitere interne Namen
  mit `vfs.zugriff.hosts`, abschalten mit `vfs.zugriff.nur-heimnetz=false`.

## 1.1.1 – 2026-12-18

Vor dem KI-Lauf sehen, was hinausgehen würde, doppelt aufgenommene Ordner zusammenführen und
KI-Vorschläge auch mit Reasoning-Modellen (etwa bei Mistral).

### Neu

- **„🙂 Nur prüfen“ vor dem KI-Lauf:** In der Rückfrage vor einem Lauf prüft VFS Sperren und Gesichter auf
  diesem Rechner und sendet nichts. Danach zeigt die Seite „KI-Vorschläge“ unter „📋 Geprüft – würde an die KI
  gehen“ genau die Bilder, die ein Lauf schicken würde; was nicht hinaus soll, anhaken und sperren, den Rest mit
  „✨ An die KI senden“ schicken. Das Ergebnis der Gesichtserkennung bleibt gespeichert, der Lauf prüft nicht
  noch einmal.
- **„📤 An die KI gesendet“** als weitere Kategorie unter „Bilder und KI“: die Bilder, die ohne Gesicht und
  ohne Sperre an die KI gingen. Ist eines dabei, das nicht hinausgehen soll (etwa ein übersehenes Gesicht),
  anhaken und sperren.
- **🔗 Dateisystem einhängen:** Liegt ein aufgenommener Ordner in einem anderen (etwa erst „WildKamera“, dann
  „P“ aufgenommen), steht er zweimal in VFS, mit getrennten Tags und Bewertungen, und jedes Bild gilt als
  Duplikat. Im Kontextmenü „🔗 In „P“ einhängen …“ (oder an „P“: „🔗 „WildKamera“ hier einhängen …“) führt VFS
  beides zusammen: Tags, Bewertungen, KI-Vorschläge, Gesichtsprüfung und KI-Sperren gehen an die Einträge unter
  „P“, die doppelten fallen weg. „WildKamera“ bleibt als Verknüpfung 🔗 oben im Baum; Doppelklick oder → öffnet
  den Ordner in „P“. Nimmt man einen Ordner auf, der schon aufgenommene enthält oder in einem liegt, fragt VFS
  gleich, ob er eingehängt werden soll. Die Dateien auf der Platte bleiben unberührt.

### Geändert

- „🙂 Mit Gesicht“ zeigt alle Bilder, auf denen VFS ein Gesicht gefunden hat, für alle Benutzer (wie die Sperren),
  auch aus „Nur prüfen“.

### Behoben

- **KI-Vorschläge mit Reasoning-Modellen** (etwa bei Mistral): Lehnt der Anbieter eine Angabe wie `temperature`
  ab („temperature is controlled by reasoning_effort for this model“), fragt VFS ohne sie noch einmal und merkt
  sich das für dieses Modell. Die Antwort darf länger sein, damit das Nachdenken des Modells sie nicht abschneidet.

## 1.1.0 – 2026-12-18

Verschlagworten im großen Stil: automatisch aus den Metadaten, viele Dateien auf einmal und mit
KI-Vorschlägen über den eigenen Zugang, mit Gesichtsschutz und Sperren für private Ordner.

### Neu

- **Automatisch verschlagworten** (Kontextmenü im Tree): Bilder, Videos und Musik eines Ordners
  samt Unterordnern bekommen Tags aus Aufnahmedatum, Ort (aus den GPS-Daten, offline), Kamera,
  Ordnernamen, schon eingetragenen Stichwörtern (Lightroom, Windows-Explorer) und bei Musik
  Interpret, Album und Genre. Ein zweiter Lauf vergibt nichts doppelt. (#30)
- **Massen-Taggen:** In der Galerie mit Strg+Klick, Shift+Klick oder „Alle auswählen“ (auch noch nicht
  geladene Bilder) viele Dateien auswählen und gemeinsam taggen. Der Tag-Dialog hat ein Suchfeld,
  zeigt bei mehreren Dateien „Strand 27/30“ mit „+ alle“ und die zuletzt vergebenen Tags. Beim
  Durchblättern im Bilddialog liegen die zuletzt vergebenen Tags auf den Tasten 1–9.
- **Tags an Ordnern gelten für alles darin**, auch in Unterordnern, in Galerie und Triage nach Tag.
- **Filter „Nur ohne Tags“** in der Galerie, um gezielt den Rest abzuarbeiten.
- **KI-Vorschläge mit eigenem Zugang:** Ein Sprachmodell mit Bildverständnis schlägt Tags vor, bevorzugt
  aus den vorhandenen. In den KI-Einstellungen (im Menü unter „FileSystem Tree“) trägt jeder seinen Anbieter und
  Schlüssel ein (Mistral, OpenAI, OpenRouter, jeder OpenAI-kompatible Dienst oder ein lokales Ollama), mit
  „Verbindung testen“.
  Starten über das Kontextmenü eines Ordners oder für ausgewählte Bilder in der Galerie; „Stoppen“ hält
  den Lauf an. Vergeben wird erst nach dem Prüfen: „✨ Vorschläge prüfen“ zeigt pro Tag die Bilder, was
  nicht passt, wird abgehakt und verworfen. Im Bilddialog lassen sich Vorschläge einzeln übernehmen.
- **Gesichtsschutz für die KI:** Bevor ein Bild an einen Anbieter im Internet geht, sucht VFS auf dem
  eigenen Rechner nach Gesichtern; Bilder mit Gesicht bleiben hier (abschaltbar in den KI-Einstellungen,
  Vorgabe: an). Das Windows-Paket wird dafür etwa 7 MB größer.
- **„🔒 Nie an KI senden“** für Ordner (samt allem darunter) und Bilder: im Kontextmenü des Trees und für
  ausgewählte Bilder in der Galerie, für alle Benutzer. Ein Schloss im Tree zeigt die Sperre.
- **„KI-Vorschläge“ im Menü**, mit der Zahl der offenen Vorschläge: eigene Seite zum Prüfen statt des Dialogs.
- **Was nicht an die KI ging** steht unten auf der Seite „KI-Vorschläge“: „🙂 Mit Gesicht – nicht gesendet“
  zeigt die zurückgehaltenen Bilder, die angehakten lassen sich gleich sperren; „🔒 Nie an KI senden“ listet
  die gesperrten Ordner und Bilder zum Aufheben. Die Meldung am Ende eines Laufs führt mit
  „Zurückgehaltene ansehen“ direkt dorthin.

### Geändert

- **Eigene Seite „Updates“** im Menü (nur in der Windows-App) statt des Update-Teils unten im Seitenmenü;
  „neu“ bzw. „Neustart“ am Menüeintrag zeigt, wenn ein Update bereitliegt.
- **„KI-Einstellungen“ im Menü** unter „FileSystem Tree“, für angemeldete Benutzer.

### Behoben

- Enter im Tag-Dialog startete auch die Suche der Galerie und hob dabei die Auswahl auf; die Pfeiltasten
  blätterten beim Tippen im Tag-Dialog im Bild darunter weiter.
- Das Profilbild in der Kopfzeile blieb oft ein kaputtes Bild: Google liefert es an localhost nicht aus.
  VFS holt es jetzt selbst; klappt das nicht, stehen dort die Initialen.
- Updates: War ein Update schon geladen, aber VFS noch nicht neu gestartet, fand „Nach Updates suchen“
  keine neuere Version mehr; nur ein Wechsel des Kanals half. Jetzt sucht ↻ neben dem Knopf auch dann,
  und eine neuere Version löst die geladene ab.

## 1.0.0 – 2026-12-17

Erstes Release.

### Neu

- **Videos und Musik:** Der Scan erkennt mp4, mov, webm, mp3, m4a und weitere Formate.
  Die Galerie zeigt bei Videos das erste Bild mit ▶ und spielt im Dialog ab, mit Spulen.
  Taggen und Bewerten wie bei Bildern; Formate, die der Browser nicht kann, öffnet die
  Windows-App im Standardprogramm. (#24)
- **Seite „Änderungen“** mit dieser Liste. Ist ein Update verfügbar, steht dort, was es bringt. (#25)
- **Neustart im offenen Tab:** Nach einem Update oder Beenden und erneutem Start lädt sich ein noch
  offener VFS-Tab von selbst neu; VFS öffnet kein zweites Fenster. (#26)
- **„In VFS öffnen“ im vorhandenen Tab:** Ist VFS schon offen, zeigt der bisherige Tab den
  Ordner und blinkt mit „📂“ im Titel; der von Windows geöffnete Tab schließt sich wieder.
- **Dateisystem aus VFS entfernen** samt virtuellem Zwilling, mit Rückfrage und Anzahl der
  betroffenen Einträge, Tags und Bewertungen. Die Dateien auf der Platte bleiben. (#22)
- **Symbol im Infobereich:** VFS.exe läuft ohne Konsolenfenster; über das Symbol VFS öffnen,
  das Log ansehen oder beenden. (#21)
- **Ersteinrichtung:** VFS.exe legt beim ersten Start `%USERPROFILE%\.vfs` an und bringt einen
  Google-Login mit. (#19)
- **Updates aus GitHub-Releases:** Kanal Release oder Snapshot wählbar, Einspielen per Neustart. (#18)
- **„In VFS öffnen“** im Kontextmenü des Windows-Explorers. (#15)
- **Windows-Paket als ZIP:** mit eigener Java-Laufzeit (VFS.exe) oder für installiertes Java
  (VFS-java.cmd). (#12, #13)

### Geändert

- Der Galerie-Knopf erscheint direkt nach dem Scan eines Ordners mit Bildern. (#23)
- „In VFS öffnen“: Der Dialog schließt sofort, gescannt wird im Hintergrund. Derselbe Ordner
  wird nur einmal aufgenommen. (#20)
- Der Baum zeigt nur die direkten Kinder eines Ordners. (#14)
- Die Image List lädt seitenweise. (#8)
- Lizenz: Apache 2.0. (#5)

### Behoben

- Scan in FileSystemService. (#9)
- Docker-Build. (#6)
- Build mit Desktop-Profil; jpackage wird auch in JAVA_HOME gefunden. (#1, #16)
- VFS-java.cmd mit JAVA_HOME, das auf `\` endet. (#17)

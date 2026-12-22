# VFS – Virtual File System

VFS ist eine Web-Anwendung, mit der sich mehrere Dateisysteme (lokale Ordner, Netzlaufwerke)
gemeinsam durchsuchen, aufräumen und verschlagworten lassen – mit Schwerpunkt auf Bildern.
VFS liest die Ordner ein und merkt sich Verzeichnisse, Dateien, Hashes, Tags und Bewertungen
in einer lokalen Datenbank. Dateien werden nie sofort gelöscht, sondern in einen Trash-Ordner verschoben.

Technik: Java 21, Spring Boot 4, Vaadin 25, H2-Datenbank, Login per OAuth2 über
[witch-auth](https://github.com/FrankS68/witch-auth).

## Funktionen

| Ansicht | Route | Was sie kann |
|---|---|---|
| **FileSystem Tree** | `/` | Baum aller Dateisysteme, Verzeichnisse und Tags. Verzeichnisse scannen, Dateien verschieben, taggen, automatisch verschlagworten, Duplikate unter einem Ordner oder Tag anzeigen und auflösen, Hashes und Thumbnails berechnen |
| **FileSystem List** | `/filesystem-list` | Dateisysteme anlegen, bearbeiten, löschen (Name, Pfad, Trash-Pfad, Beschreibung); Scan, Hashes, Thumbnails |
| **Gallery** | `/gallery` | Bilder, Videos und Musik durchsuchen, ansehen bzw. abspielen, mehrere auswählen (Strg+Klick, Shift+Klick, „Alle auswählen“), taggen, Tags bearbeiten, verschieben; Filter „Nur ohne Tags“; beim Durchblättern Schnell-Tags auf den Tasten 1–9 |
| **Image List** | `/imagelist` | Bilder als Tabelle |
| **Triage** | `/triage` | Bilder, Videos und Musik eines Ordners oder Tags gemeinsam bewerten: 👍 Behalten oder 🗑 Trash, pro Benutzer. Serienbilder werden erkannt und lassen sich zusammen bewerten. Ein Admin verschiebt danach die Bilder mit Konsens für Trash |
| **Duplikate** | `/duplicates` | Doppelte Dateien finden und in den Trash verschieben |

Wichtige Regeln:

- **Duplikate** werden nur über den Inhalt erkannt (SHA-256-Hash), nie über den Dateinamen.
  Dateien ohne Hash gelten als „nicht geprüft“ und werden nie automatisch als Duplikat behandelt.
- **Trash:** Jedes Dateisystem hat einen eigenen Trash-Pfad. „In Trash“ verschiebt die Datei dorthin;
  bei Namensgleichheit wird ein Suffix angehängt (`bild_1.jpg`).
- **Anmeldung:** Lesen geht ohne Login (Tree, Gallery, Image List), ändernde Aktionen, Triage,
  Duplikate und die FileSystem-Liste nur angemeldet. Der erste Login mit
  `witch-auth.first-admin-email` wird Admin.
- **Mehrere Rechner, ein Netzlaufwerk:** Ist im Dialog eines Dateisystems „Mit anderen Rechnern
  abgleichen“ an, gleicht VFS Tags, Bewertungen, KI-Sperren, Gesichter und KI-Vorschläge über den
  versteckten Ordner `.vfs` im Wurzelordner des Laufwerks ab. Jeder Rechner schreibt nur seine eigenen
  Änderungen in `.vfs/<rechner>.properties` (Pfade relativ zum Laufwerk, daher egal ob `P:\` oder
  `\\nas\fotos`) und merkt sich dort, wie weit er die anderen gelesen hat; was alle gelesen haben,
  löscht er wieder. Bei Widersprüchen gewinnt die jüngere Änderung. Ein neuer Rechner bekommt einmal den
  vollständigen Stand der anderen zum Zusammenführen; wer über 30 Tage nicht da war, ebenso. Änderungen an
  Dateien, die ein Rechner noch nie eingelesen hat, übernimmt er beim Aufklappen des Ordners.
  Takt: `vfs.laufwerksinfos.takt` (eigene Änderungen schreiben, Standard 5 s) und
  `vfs.laufwerksinfos.pruefen` (nach fremden sehen, Standard 30 s).
- **Nur im Heimnetz:** VFS antwortet nur, wenn die Adresse im
  Browser intern ist (interne IP, `localhost`, Name ohne Punkt, `*.fritz.box`, `*.local`,
  `*.lan`, `*.home.arpa`, `*.internal` oder aus `vfs.zugriff.hosts`) und die Verbindung aus dem
  Heimnetz kommt (auch jeder Absender, den ein Proxy in `X-Forwarded-For`/`Forwarded`
  weiterreicht). Von draußen, z. B. über eine öffentliche Domain, gibt es „Kein Zugriff“, auch
  nicht mit Login. Abschalten mit `vfs.zugriff.nur-heimnetz=false`.
- **Videos und Musik** erkennt der Scan an der Dateiendung (Video: mp4, m4v, mov, webm, ogv, mkv,
  avi, wmv, mpg, mpeg, 3gp, mts, m2ts; Musik: mp3, m4a, aac, wav, ogg, oga, opus, flac, wma).
  Sie zählen für den Galerie-Knopf wie Bilder und lassen sich genauso taggen und bewerten.
  Die Galerie zeigt bei Videos das erste Bild (vom Browser erzeugt, ohne ffmpeg) mit ▶, bei Musik ein
  Notensymbol; ein Klick spielt ab, mit Spulen. Formate, die der Browser nicht kann (z.B. avi, mkv,
  wmv, wma), zeigen nur ein Symbol. In der Windows-App öffnet „Im Video-Player öffnen“ die Datei im
  Standardprogramm.
- **Tags an Ordnern** gelten für alle Dateien darin, auch in Unterordnern: Galerie und Triage nach
  einem Tag zeigen sie mit, der Bilddialog zeigt sie als „(Ordner)“, und „Nur ohne Tags“ lässt sie weg.
- **Tag-Dialog:** oben die vergebenen Tags (bei mehreren Dateien mit Anzahl, z.B. „Strand 27/30“, und
  „+ alle“), darunter ein Suchfeld. Enter weist einen passenden Tag zu oder legt den eingegebenen Pfad
  neu an (`Urlaub/Kreta`). „Zuletzt“ zeigt die in dieser Sitzung zuletzt vergebenen Tags; die ersten neun
  liegen im Bilddialog der Galerie auf den Tasten 1–9 (nochmal drücken entfernt den Tag wieder).
- **Automatisch verschlagworten** (Kontextmenü im Tree, angemeldet): Alle Bilder, Videos und
  Musikstücke eines Ordners samt Unterordnern (oder eine einzelne Datei) bekommen Tags aus ihren
  Metadaten. Noch nicht eingelesene Unterordner werden dabei eingelesen.

  | Tag | Quelle |
  |---|---|
  | `Datum/2019/07 Juli` | Aufnahmedatum (EXIF, bei Videos die Aufnahmezeit); sonst ein Datum im Datei- oder Ordnernamen (`IMG_20190714_…`, `2019-07 Kreta`, `Sylt 2018`) |
  | `Ort/Griechenland/Chania` | GPS-Position: nächster Ort mit mindestens 5000 Einwohnern im Umkreis von 25 km, offline aus der mitgelieferten GeoNames-Liste |
  | `Kamera/Canon EOS 80D` | Hersteller und Modell |
  | `Ordner/Kreta` | Ordnernamen unterhalb des Dateisystems, ohne Datumsangaben und ohne Namen wie „DCIM“, „100CANON“ oder „Neuer Ordner“ |
  | `Stichwort/…` | eingebettete Stichwörter: IPTC und XMP (Lightroom, Picasa & Co.), Windows-„Markierungen“ |
  | `Musik/Interpret/…`, `Musik/Album/…`, `Musik/Genre/…` | ID3- und andere Musik-Tags |

  Die Tags gehören dem angemeldeten Benutzer und sind privat, außer man setzt in der Rückfrage das
  Häkchen „öffentlich“. Ein zweiter Lauf vergibt nichts doppelt, von Hand vergebene Tags bleiben.
  Die Ortsliste erzeugt `scripts/orte-aktualisieren.sh` neu.
- **KI-Vorschläge** („bring your own API“, angemeldet): Ein Sprachmodell mit Bildverständnis schlägt
  Tags vor, bevorzugt aus den vorhandenen. Jeder Benutzer trägt unter „KI-Einstellungen“ (im Menü unter
  „KI-Vorschläge“) seinen eigenen Anbieter ein: Mistral, OpenAI, OpenRouter oder jeder andere mit
  OpenAI-kompatibler Schnittstelle
  (`…/v1/chat/completions`), auch ein lokales Ollama oder LM Studio ohne Schlüssel.
  - Starten: Kontextmenü eines Ordners im Tree („✨ KI-Vorschläge holen …“) oder ausgewählte Bilder in
    der Galerie. Die Rückfrage zeigt Anzahl und Ziel; „Stoppen“ in der Fortschrittsmeldung hält an.
  - Pro Bild geht ein verkleinertes, richtig gedrehtes JPEG (höchstens 768 Pixel) an den Anbieter.
    Schon angesehene Bilder fragt ein neuer Lauf nur auf Wunsch noch einmal.
  - **Gesichtsschutz** (Vorgabe: an): Vor dem Senden sucht VFS auf dem eigenen Rechner nach Gesichtern
    (Modell UltraFace, 1,5 MB, mit ONNX Runtime); Bilder mit Gesicht gehen nicht hinaus. Die Schwelle
    ist bewusst niedrig, lieber ein Bild zu viel zurückhalten. Bei einem Modell auf dem eigenen Rechner
    (Ollama) entfällt die Prüfung, da geht ohnehin nichts hinaus.
  - **„🔒 Nie an KI senden“** im Kontextmenü eines Ordners oder Bildes im Tree (oder für ausgewählte
    Bilder in der Galerie): gilt für alle Benutzer und alles darunter, auch für ein Modell auf dem eigenen
    Rechner. Das Schloss im Tree zeigt die Sperre.
  - **„🙂 Nur prüfen“** in der Rückfrage vor einem Lauf: Sperren und Gesichter werden auf diesem Rechner
    geprüft, nichts wird gesendet. „📋 Geprüft – würde an die KI gehen“ auf der Seite „KI-Vorschläge“ zeigt
    dann genau, was ein Lauf schicken würde; dort sperren, was nicht hinaus soll, und den Rest senden.
  - Unten auf der Seite „KI-Vorschläge“ („Bilder und KI“): was an die KI ging (zum Nachsehen; ein
    übersehenes Gesicht lässt sich nachträglich sperren), die Bilder mit Gesicht (die angehakten lassen sich
    gleich sperren) und alle Sperren zum Aufheben.
  - Vergeben wird nichts von selbst: „KI-Vorschläge“ im Menü (die Zahl daneben: offene Vorschläge) zeigt
    die Vorschläge nach Tag, mit den Bildern als Kacheln; was nicht passt, abhaken, dann übernehmen. Im Bilddialog stehen
    die Vorschläge zum einzelnen Bild (Klick übernimmt, ✕ verwirft). Verworfenes wird nicht wieder
    vorgeschlagen.
  - Neue Tags kommen unter `Motiv/…`; die Metadaten-Zweige (`Datum`, `Ort`, `Kamera`, `Ordner`, `Musik`)
    bleiben der automatischen Verschlagwortung vorbehalten.
  - Der API-Schlüssel liegt nur in der lokalen Datenbank und wird nie wieder angezeigt; die Kosten
    rechnet der Anbieter über den eigenen Schlüssel ab.
- **Hilfe und Wünsche:** Oben rechts öffnet „❓ Wie geht das?“ die Hilfe (aus
  `src/main/resources/help/hilfe.md`; die Zeile `Seiten:` unter einem Thema legt fest, auf welchen Seiten
  es zuerst kommt). „👎 Das ist doof“ legt einen Wunsch als Aufgabe in Vikunja an
  (`PUT /api/v1/projects/{id}/tasks`), mit Seite, Benutzer und Version. „Meine Wünsche“ im Menü listet die
  abgeschickten Wünsche (Text in der lokalen DB gemerkt) mit dem Stand aus Vikunja (`GET /api/v1/tasks/{id}`,
  Recht „Tasks → read_one“); Admins sehen die aller. Adresse, Projekt (Nummer oder einfach die Adresse
  des Projekts, `…/projects/15/61` → 15) und API-Token (Rechte „Projects → read_one“ und „Tasks → create“) trägt ein Admin unter „Administration“ → „💡 Wünsche
  (Vikunja)“ ein; der Token liegt nur in der lokalen Datenbank und wird nie wieder angezeigt.
- Beim Start entfernt VFS doppelte DB-Einträge (gleiche Adresse und System) und ergänzt fehlende
  Dateiattribute (Größe, Erstell- und Änderungsdatum). Videos und Musik, die ein älterer Scan als
  einfache Datei aufgenommen hat, werden dabei zu Medien (Tags und Bewertungen bleiben).

## Projektstruktur

```
src/main/java/consulting/segieth
├── Application.java              Einstieg (Spring Boot), scannt auch de.witchcafe.auth
├── DesktopLauncher.java          nur Profil "desktop": Browser öffnen, zweite Instanz verhindern
├── base/ui                       MainLayout, ViewToolbar
└── vfs
    ├── ai                        KI-Vorschläge: Einstellungen, Aufruf (OpenAI-kompatibel), Vorschläge
    ├── autotag                   Automatische Verschlagwortung: Metadaten, Ordnernamen, Ortssuche
    ├── domain                    Entities und Repositories (FileNode, FileSystem, ImageFile, Tag, FileVote)
    ├── service                   Scan, Hashes, Duplikate, Verschieben, Tags, Triage, Thumbnails
    └── ui/view                   Vaadin-Views und Dialoge
src/main/resources
├── application.properties        gemeinsame Einstellungen, Endpunkte der OAuth-Provider
├── geo/orte.tsv.gz               Ortsliste für Orts-Tags (GeoNames, CC BY 4.0)
└── application-desktop.properties  Profil für VFS.exe
src/test/resources
└── application-test.properties   Profil für Tests (In-Memory-Datenbank)
config/application.properties.example   Vorlage für die OAuth-Secrets
```

## Voraussetzungen

- **Java 21** (oder neuer)
- **Zugriff auf witch-auth:** Die Abhängigkeit `de.witchcafe:witch-auth` liegt in GitHub Packages.
  Maven braucht dafür in `~/.m2/settings.xml` (Windows: `%USERPROFILE%\.m2\settings.xml`) einen Server
  `github` mit einem GitHub-Token (Classic) mit dem Recht `read:packages`:

  ```xml
  <settings>
    <servers>
      <server>
        <id>github</id>
        <username>FrankS68</username>
        <password>ghp_...</password>
      </server>
    </servers>
  </settings>
  ```

  Token erzeugen: GitHub → Settings → Developer settings → Personal access tokens → Tokens (classic).

## OAuth-Zugangsdaten

Secrets gehören nicht ins Repository. `config/application.properties.example` nach
`config/application.properties` kopieren und mindestens einen Provider eintragen
(die Datei ist in `.gitignore`). Nur dort eingetragene Provider erscheinen auf der Login-Seite.
Die Callback-URL beim Provider ist `http://localhost:8080/login/oauth2/code/<id>`,
z. B. `.../code/google`.

## Starten (Entwicklung)

```bash
./mvnw
```

Unter Windows `mvnw.cmd`. Die App läuft auf `http://localhost:8080/`, der Browser öffnet sich
automatisch. Die Datenbank liegt in `data/mydb.mv.db` im Projektordner; sie ist lokal und wird
nicht eingecheckt.

## Tests

```bash
./mvnw test
```

Die Tests laufen im Profil `test` mit einer In-Memory-Datenbank und legen sich eigene temporäre
Verzeichnisse an. Sie brauchen weder ein bestimmtes Laufwerk noch die lokale Datenbank und
verändern sie auch nicht.

## Windows-Paket (VFS.exe)

```bash
./mvnw clean package -Pdesktop -DskipTests
```

Das muss auf einem Windows-Rechner laufen (jpackage baut nur für das eigene System).
Ergebnis:

| Datei | Wozu |
|---|---|
| `target/dist/VFS-1.0.0-windows.zip` | mit eigener Java-Laufzeit: entpacken, `VFS\VFS.exe` starten |
| `target/dist/VFS-1.0.0-windows-ohne-java.zip` | ohne Laufzeit, für Rechner mit Java ab 21: entpacken, `VFS\VFS-java.cmd` starten |
| `target/dist/VFS/` | das große Paket ungepackt, zum Ausprobieren auf dem Build-Rechner |

Auf dem Zielrechner braucht es kein Maven, nur die Secrets-Datei (siehe unten).
Das große Paket enthält beide Starter nebeneinander:

| Starter | Java |
|---|---|
| `VFS.exe` | die mitgelieferte Laufzeit, unabhängig davon, was installiert ist |
| `VFS-java.cmd` | das installierte Java: `%JAVA_HOME%\bin\java.exe`, sonst `java` aus dem `PATH` |

Beide nutzen dasselbe Jar und dieselben Daten unter `%USERPROFILE%\.vfs`.

Als Laufzeit wird die Java-Installation, mit der Maven läuft, komplett ins Paket kopiert
(auch eine JRE ohne `jmods` wie Eclipses JustJ). Eine andere Laufzeit ab Java 21 wählt
man mit `-Ddesktop.runtime-image=C:\pfad\zur\jre`.

Zum Packen braucht der Build-Rechner `jpackage` aus einem JDK ab 21. Gesucht wird in
der Java-Installation, mit der Maven läuft, danach in `JAVA_HOME`. Läuft Maven mit einer
JRE ohne `jpackage`, etwa mit JustJ aus Eclipse, reicht ein installiertes JDK, auf das
`JAVA_HOME` zeigt:

```bash
winget install EclipseAdoptium.Temurin.21.JDK
```

Alternativ gibt man den Pfad direkt an:
`-Ddesktop.jpackage="C:\Program Files\Eclipse Adoptium\jdk-21…\bin\jpackage.exe"`.

VFS.exe läuft ohne Konsolenfenster und öffnet beim Start den Browser auf
`http://localhost:8080/`. Solange VFS läuft, steht ein Ordner-Symbol im Infobereich
neben der Uhr: Doppelklick öffnet VFS im Browser, das Menü bietet „VFS öffnen“,
„Log anzeigen“ (`.vfs\logs\vfs.log`) und „Beenden“. Startfehler zeigt VFS in einem
Meldungsfenster. `VFS-java.cmd` läuft weiterhin mit Konsolenfenster. Ein zweiter
Start öffnet nur den Browser zur laufenden Instanz. VFS ist im Desktop-Betrieb nur
auf dem eigenen Rechner erreichbar (`127.0.0.1`).

### „In VFS öffnen“ im Explorer

Unten im Seitenmenü schaltet „„In VFS öffnen“ im Explorer“ einen Eintrag im
Kontextmenü des Windows-Explorers ein und aus: Rechtsklick auf einen Ordner, ein
Laufwerk oder in einen geöffneten Ordner. Der Eintrag startet VFS mit dem Ordner
(läuft VFS schon, nur den Browser) und zeigt ihn im FileSystem Tree aufgeklappt und
markiert; fehlende Ebenen werden dabei gescannt. Liegt der Ordner in keinem
Dateisystem, bietet VFS an, ihn als neues aufzunehmen (nur angemeldet).

Der Schalter erscheint nur unter Windows und wenn VFS über `VFS.exe` oder
`VFS-java.cmd` läuft; eingetragen wird der Starter, über den VFS gerade läuft. Der
Eintrag liegt unter `HKEY_CURRENT_USER\Software\Classes` (nur für den eigenen
Benutzer, keine Administratorrechte). Wer den VFS-Ordner verschiebt, schaltet den
Eintrag danach einmal aus und wieder ein.

Ohne Explorer geht dasselbe über die Adresse `http://localhost:8080/?open=C:\Fotos`
oder `VFS.exe "C:\Fotos"`.

Ist VFS schon in einem Browser-Tab offen, öffnet sich der Ordner dort: Windows öffnet zwar
einen neuen Tab (`/uebergabe?open=…`), der gibt den Ordner aber an den zuletzt benutzten
VFS-Tab weiter und schließt sich wieder. Der VFS-Tab zeigt dann „📂“ im Titel, bis man zu ihm
wechselt. Ohne offenen VFS-Tab bleibt der neue Tab und zeigt den Ordner selbst. Kann der
Browser den Tab nicht schließen, steht dort ein Hinweis mit „Lieber hier weiterarbeiten“.

Die EXE nutzt das Spring-Profil `desktop` mit festen Pfaden unter `%USERPROFILE%\.vfs`:

| Was | Pfad |
|---|---|
| Datenbank | `.vfs\data\mydb.mv.db` |
| OAuth-Secrets | `.vfs\config\application.properties` (Vorlage: `config/application.properties.example`) |
| Log | `.vfs\logs\vfs.log` |

Das Paket aus dem GitHub-Build bringt einen **Google-Login** mit (OAuth-Client vom Typ
Desktop-App, Client-ID in `pom.xml`, Secret im Repository-Secret `GOOGLE_DESKTOP_CLIENT_SECRET`).
Damit startet VFS.exe ohne Einrichtung; die Secrets-Datei braucht man nur für weitere Provider
oder einen eigenen Google-Client, der den eingebauten dann ersetzt.

Ein lokal gebautes Paket ohne Secret (`-Dvfs.google.client-secret=...` fehlt) legt beim ersten
Start die Secrets-Datei aus der Vorlage an und öffnet sie im Editor. Solange dort kein Provider
mit `client-id` eingetragen ist, erklärt VFS das in einem Meldungsfenster und beendet sich.
Beim ersten Start ist die Datenbank leer; Dateisysteme legt man unter „FileSystem List“ an.

### Updates

Die Seite „Updates“ (im Menü, nur in der Windows-App und nur für Admins; „neu“ bzw. „Neustart“ daneben, wenn ein
Update bereitliegt) zeigt die laufende Version und den Update-Kanal:

| Kanal | Woher |
|---|---|
| Release | freigegebene Versionen: GitHub-Release `vX.Y.Z` |
| Snapshot | zusätzlich jeder Stand von `main`: Vorab-Release `snapshot` |

VFS sucht beim Start nach einer neueren Version im gewählten Kanal, sonst über
„Nach Updates suchen“. „Update … laden“ lädt das Paket der eigenen Variante (mit oder
ohne Java), prüft die SHA-256-Prüfsumme und packt es nach `%USERPROFILE%\.vfs\updates`
aus. „Jetzt neu starten“ beendet VFS; ein Skript wartet darauf, kopiert das neue
Paket über die Installation und startet VFS wieder (Protokoll:
`.vfs\updates\update.log`). Daten und Einstellungen unter `.vfs` bleiben unberührt.
↻ neben dem Knopf sucht erneut, auch wenn ein Update schon geladen ist: Gibt es inzwischen
eine neuere Version, wird sie statt der geladenen angeboten.

Ein offener VFS-Tab lädt sich nach dem Neustart von selbst neu; VFS öffnet dann kein zweites
Fenster. Das gilt auch für Beenden über das Symbol im Infobereich und späteres Starten: VFS
merkt sich beim Beenden, ob noch ein Tab offen war (`.vfs\browser-tab-offen`), und wartet beim
nächsten Start bis zu 10 Sekunden, ob er sich meldet. Nur sonst öffnet es den Browser.
Startet „In VFS öffnen“ VFS neu, bekommt der wieder verbundene Tab den Ordner auf die gleiche
Weise.

Neuer ist, was eine höhere Build-Nummer hat. Ein selbst gebautes Paket hat Build 0,
dafür wird also jedes veröffentlichte Paket angeboten. Die Pakete baut der Workflow
`.github/workflows/windows-paket.yml` auf einem Windows-Server von GitHub:

| Auslöser | Ergebnis |
|---|---|
| Merge auf `main`, der in `CHANGELOG.md` einen neuen Abschnitt `## X.Y.Z – …` bringt (oberster Versionsabschnitt, noch ohne Tag) | Release `vX.Y.Z`; der Workflow legt den Tag selbst an |
| jeder andere Merge auf `main` | Vorab-Release `snapshot`, ersetzt das vorige |
| Tag `vX.Y.Z` von Hand (z.B. „Draft a new release“ auf GitHub) | Release `vX.Y.Z` |
| Pull Request | nur Bauen und Testen; die ZIPs hängen 7 Tage am Lauf |

### Änderungen

Was jede Version bringt, steht in [`CHANGELOG.md`](CHANGELOG.md). VFS zeigt die Datei auf der
Seite „Änderungen“ (Link unten im Seitenmenü) und markiert die laufende Version. Bietet die
Windows-App ein Update an, lädt die Seite für Admins die Änderungsliste dieses Updates und zeigt
oben, was dazukommt.

Der Workflow hängt `CHANGELOG.md` an jedes Release und nimmt den passenden Abschnitt als
Release-Text: beim Release den Abschnitt `## X.Y.Z – …`, beim Snapshot „Unveröffentlicht“.

- Jeder Pull Request trägt seine Änderung unter `## Unveröffentlicht` ein.
- **Release:** ein Pull Request, der „Unveröffentlicht“ in `## X.Y.Z – JJJJ-MM-TT` umbenennt und
  darüber ein neues, leeres „Unveröffentlicht“ setzt. Sein Merge baut das Release `vX.Y.Z`;
  der Lauf des Pull Requests kündigt das schon an („Nach dem Merge entsteht Release …“).
- Fehlt bei einem Tag von Hand der Abschnitt zur Version, erzeugt GitHub den Text aus den
  Pull Requests.

witch-auth kommt dabei aus GitHub Packages. Reicht das automatische Token des
Workflows dafür nicht, ein Token mit `read:packages` als Repository-Secret
`WITCH_AUTH_TOKEN` hinterlegen.

Updates gibt es nur, wenn VFS über `VFS.exe` oder `VFS-java.cmd` aus einem
entpackten Paket läuft, nicht beim Start aus der IDE.

## Docker

**Bauen:** `witch-auth` kommt aus GitHub Packages, deshalb braucht der Build einen GitHub-Token
mit `read:packages`. Er wird als Build-Secret übergeben und landet nicht im Image:

```bash
GITHUB_TOKEN=ghp_... docker build --secret id=github_token,env=GITHUB_TOKEN -t vfs .
```

Unter Windows (PowerShell) erst `$env:GITHUB_TOKEN="ghp_..."` setzen, dann
`docker build --secret id=github_token,env=GITHUB_TOKEN -t vfs .`

**Starten:** Der Container nutzt das Spring-Profil `docker`:

| Was | Im Container |
|---|---|
| Datenbank | Volume `/data` (sonst ist sie mit dem Container weg) |
| OAuth-Secrets | `/config/application.properties` (Vorlage: `config/application.properties.example`) oder Umgebungsvariablen |
| Ordner, die VFS verwalten soll | beliebig einbinden, z. B. `/fotos` |

```bash
docker run -d --name vfs -p 8080:8080 -v vfs-data:/data -v ./config:/config:ro -v /pfad/zu/fotos:/fotos vfs
```

Statt der Datei gehen auch Umgebungsvariablen, z. B.
`-e SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_GOOGLE_CLIENT_ID=...` und `..._CLIENT_SECRET=...`.

Ohne OAuth-Secrets startet VFS nur zum Lesen: Taggen, Verschieben, Triage, Duplikate und das
Anlegen von Dateisystemen brauchen den Login. Dateisysteme legt man mit dem Pfad **im Container**
an (im Beispiel `/fotos`). Läuft VFS hinter einem Reverse-Proxy, muss die Callback-URL beim
OAuth-Provider auf dessen Adresse zeigen (`https://<host>/login/oauth2/code/<id>`).

VFS ist nur aus dem Heimnetz erreichbar (siehe „Nur im Heimnetz“ oben). Über die öffentliche
Domain gilt das auch dann, wenn Docker die Absenderadresse durch die des Docker-Netzes ersetzt
(etwa bei IPv6): Dann entscheidet der Name im Browser. Ein Reverse-Proxy sollte den Namen
(`Host` oder `X-Forwarded-Host`) und den Absender (`X-Forwarded-For`) durchreichen.

## Lizenz

[Apache License 2.0](LICENSE) – Copyright 2026 Frank Segieth.

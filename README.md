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
| **FileSystem Tree** | `/` | Baum aller Dateisysteme, Verzeichnisse und Tags. Verzeichnisse scannen, Dateien verschieben, taggen, Duplikate unter einem Ordner oder Tag anzeigen und auflösen, Hashes und Thumbnails berechnen |
| **FileSystem List** | `/filesystem-list` | Dateisysteme anlegen, bearbeiten, löschen (Name, Pfad, Trash-Pfad, Beschreibung); Scan, Hashes, Thumbnails |
| **Gallery** | `/gallery` | Bilder durchsuchen, mehrere auswählen, taggen, Tags bearbeiten, verschieben |
| **Image List** | `/imagelist` | Bilder als Tabelle |
| **Triage** | `/triage` | Bilder eines Ordners oder Tags gemeinsam bewerten: 👍 Behalten oder 🗑 Trash, pro Benutzer. Serienbilder werden erkannt und lassen sich zusammen bewerten. Ein Admin verschiebt danach die Bilder mit Konsens für Trash |
| **Duplikate** | `/duplicates` | Doppelte Dateien finden und in den Trash verschieben |

Wichtige Regeln:

- **Duplikate** werden nur über den Inhalt erkannt (SHA-256-Hash), nie über den Dateinamen.
  Dateien ohne Hash gelten als „nicht geprüft“ und werden nie automatisch als Duplikat behandelt.
- **Trash:** Jedes Dateisystem hat einen eigenen Trash-Pfad. „In Trash“ verschiebt die Datei dorthin;
  bei Namensgleichheit wird ein Suffix angehängt (`bild_1.jpg`).
- **Anmeldung:** Lesen geht ohne Login (Tree, Gallery, Image List), ändernde Aktionen, Triage,
  Duplikate und die FileSystem-Liste nur angemeldet. Der erste Login mit
  `witch-auth.first-admin-email` wird Admin.
- Beim Start entfernt VFS doppelte DB-Einträge (gleiche Adresse und System) und ergänzt fehlende
  Dateiattribute (Größe, Erstell- und Änderungsdatum).

## Projektstruktur

```
src/main/java/consulting/segieth
├── Application.java              Einstieg (Spring Boot), scannt auch de.witchcafe.auth
├── DesktopLauncher.java          nur Profil "desktop": Browser öffnen, zweite Instanz verhindern
├── base/ui                       MainLayout, ViewToolbar
└── vfs
    ├── domain                    Entities und Repositories (FileNode, FileSystem, ImageFile, Tag, FileVote)
    ├── service                   Scan, Hashes, Duplikate, Verschieben, Tags, Triage, Thumbnails
    └── ui/view                   Vaadin-Views und Dialoge
src/main/resources
├── application.properties        gemeinsame Einstellungen, Endpunkte der OAuth-Provider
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

Ergebnis ist der Ordner `target/dist/VFS/` mit `VFS.exe` und eigener Java-Laufzeit.
Auf dem Zielrechner muss kein Java installiert sein; der ganze Ordner wird kopiert.

Als Laufzeit wird die Java-Installation, mit der Maven läuft, komplett ins Paket kopiert
(auch eine JRE ohne `jmods` wie Eclipses JustJ). Eine andere Laufzeit ab Java 21 wählt
man mit `-Ddesktop.runtime-image=C:\pfad\zur\jre`.

Beim Start öffnet VFS ein Konsolenfenster mit dem Log und danach den Browser auf
`http://localhost:8080/`. Wer das Konsolenfenster schließt, beendet VFS. Ein zweiter
Start öffnet nur den Browser zur laufenden Instanz. VFS ist im Desktop-Betrieb nur
auf dem eigenen Rechner erreichbar (`127.0.0.1`).

Die EXE nutzt das Spring-Profil `desktop` mit festen Pfaden unter `%USERPROFILE%\.vfs`:

| Was | Pfad |
|---|---|
| Datenbank | `.vfs\data\mydb.mv.db` |
| OAuth-Secrets | `.vfs\config\application.properties` (Vorlage: `config/application.properties.example`) |
| Log | `.vfs\logs\vfs.log` |

Ohne die Secrets-Datei startet VFS nicht, weil mindestens ein OAuth-Provider aktiv sein muss.
Beim ersten Start ist die Datenbank leer; Dateisysteme legt man unter „FileSystem List“ an.

## Docker

```bash
docker build -t vfs:latest .
```

Hinweis: Der Build im Container braucht ebenfalls Zugriff auf witch-auth in GitHub Packages;
das `Dockerfile` reicht dafür noch keine Zugangsdaten durch.

## Lizenz

[Apache License 2.0](LICENSE) – Copyright 2026 Frank Segieth.

# Hilfe zu VFS
<!--
Jedes Thema beginnt mit „## Titel“. Die Zeile „Seiten: …“ direkt darunter (optional) nennt die
Routen, auf denen „Wie geht das?“ dieses Thema zuerst zeigt ("" ist der FileSystem Tree).
-->

## Erste Schritte
Seiten: ""

VFS zeigt deine Ordner und Dateien als **Baum** (FileSystem Tree) und merkt sich dazu Tags,
Bewertungen und KI-Vorschläge in seiner eigenen Datenbank. An den Dateien auf der Platte ändert
VFS nur etwas, wenn du ausdrücklich verschiebst oder in den Trash legst.

1. **Dateisystem aufnehmen:** im Tree oben auf **+** (Neues Dateisystem), Namen und Pfad eintragen
   (z. B. `P:\Fotos`), dazu einen Trash-Pfad für aussortierte Dateien.
2. **Einlesen:** Ordner auswählen und **Verzeichnis scannen**. Unterordner werden beim Aufklappen
   eingelesen.
3. **Anschauen:** Bei Ordnern mit Bildern stehen rechts in der Zeile die Knöpfe 🖼 **Gallery** und
   🚩 **Triage**.

Lesen geht ohne Anmeldung. Taggen, Verschieben, Bewerten und Aufräumen nur angemeldet (**Anmelden**
oben rechts).

## Ordner aus dem Windows-Explorer öffnen
Seiten: ""

In der Windows-App gibt es unten im Menü den Schalter **„In VFS öffnen“ im Explorer**. Ist er an,
findest du im Explorer per Rechtsklick auf einen Ordner den Eintrag **In VFS öffnen**.

- Ist VFS schon in einem Browser-Tab offen, öffnet sich der Ordner dort (der Tab blinkt im Titel).
- Gehört der Ordner zu keinem Dateisystem, fragt VFS, ob er aufgenommen werden soll.
- Liegt ein neuer Ordner **über** einem schon bekannten, bietet VFS an, den bekannten
  **einzuhängen** (siehe „Einhängen und Verknüpfungen“).

## Tags vergeben
Seiten: "", gallery

- **Eine Datei oder ein Ordner:** im Tree auf 🏷 in der Zeile, oder Rechtsklick → **Tags bearbeiten**.
- **Mehrere:** im Tree mit Häkchen auswählen und unten **🏷 Taggen**, oder in der Gallery
  auswählen (Strg+Klick, Shift+Klick, „Alle auswählen“).
- **Im Tag-Dialog** stehen oben die vergebenen Tags (bei mehreren Dateien mit Anzahl, z. B.
  „Strand 27/30“, und „+ alle“). Ins Suchfeld tippen, **Enter** weist einen passenden Tag zu oder
  legt einen neuen an. Mit `/` entstehen Unter-Tags: `Urlaub/Kreta`.
- **Tags an Ordnern** gelten für alles darin, auch in Unterordnern. Im Bilddialog stehen sie als
  „(Ordner)“.
- Tags gehören dir und sind **privat**. Im Tree unter „Tags“ macht das Schloss in der Zeile einen Tag öffentlich (dann steht dort ein Globus).

## Schnell taggen mit den Tasten 1–9
Seiten: gallery

Im Bilddialog der Gallery (Bild anklicken) liegen die zuletzt vergebenen Tags auf den Tasten
**1–9**. Taste drücken weist den Tag zu, nochmal drücken nimmt ihn wieder weg. Mit den Pfeiltasten
blätterst du weiter. „Zuletzt“ im Tag-Dialog zeigt, welche Tags gerade auf den Tasten liegen.

## Automatisch verschlagworten
Seiten: ""

Rechtsklick auf einen Ordner (oder eine Datei) im Tree → **Automatisch verschlagworten …**. VFS liest
die Metadaten aller Bilder, Videos und Musikstücke darunter und vergibt Tags:

| Tag | woher |
|---|---|
| `Datum/2019/07 Juli` | Aufnahmedatum, sonst Datum im Datei- oder Ordnernamen |
| `Ort/Griechenland/Chania` | GPS-Position (offline, nächster größerer Ort) |
| `Kamera/…` | Hersteller und Modell |
| `Ordner/…` | Ordnernamen |
| `Stichwort/…` | eingebettete Stichwörter (Lightroom, Picasa, Windows) |
| `Musik/…` | Interpret, Album, Genre |

Ein zweiter Lauf vergibt nichts doppelt, deine von Hand vergebenen Tags bleiben. In der Rückfrage
kannst du die Tags gleich **öffentlich** machen.

## Gallery: Bilder, Videos, Musik
Seiten: gallery, imagelist

- Öffnen über 🖼 in der Zeile eines Ordners oder Tags im Tree.
- Klick auf ein Bild öffnet den **Bilddialog**: groß ansehen, blättern, taggen, bewerten.
  Videos und Musik spielen dort ab.
- **Nur ohne Tags** zeigt, was noch nicht verschlagwortet ist.
- Auswählen mit Strg+Klick, Shift+Klick oder „Alle auswählen“, dann taggen, verschieben,
  KI-Vorschläge holen oder für die KI sperren.
- Formate, die der Browser nicht abspielen kann (avi, mkv, wmv …), zeigen nur ein Symbol. In der
  Windows-App öffnet **Im Video-Player öffnen** sie im Standardprogramm.

## Triage: gemeinsam aussortieren
Seiten: triage

Triage ist zum gemeinsamen Ausmisten (angemeldet). Öffnen über 🚩 in der Zeile eines Ordners oder
Tags.

- Jeder bewertet für sich: **👍 Behalten** oder **🗑 Trash**.
- **Serienbilder** erkennt VFS und lässt sie zusammen bewerten.
- Haben sich alle auf Trash geeinigt (Konsens), verschiebt ein **Admin** diese Bilder in den
  Trash-Pfad des Dateisystems.

## Duplikate finden und aufräumen
Seiten: duplicates, ""

1. Erst **Hashes berechnen** (Knopf im Tree). Duplikate erkennt VFS nur am Inhalt (SHA-256), nie am
   Namen. Dateien ohne Hash gelten als „nicht geprüft“.
2. Dann die Seite **Duplikate**, oder im Tree Rechtsklick → **Duplikate anzeigen** (nur unter diesem
   Ordner). Doppelte Dateien zeigt der Tree mit einem Symbol an.
3. Die überzähligen Kopien **in den Trash** verschieben. Bei gleichem Namen hängt VFS ein Suffix an
   (`bild_1.jpg`).

## Verschieben und Trash
Seiten: "", gallery

- **Verschieben:** Rechtsklick → **Verschieben nach...**, oder mehrere auswählen und
  **📁 Verschieben**. VFS verschiebt die Dateien wirklich auf der Platte; Tags und Bewertungen
  wandern mit.
- **Trash:** Jedes Dateisystem hat einen eigenen Trash-Pfad (im Dialog des Dateisystems). Dort landet,
  was du aussortierst. Endgültig gelöscht wird nichts.

## KI-Vorschläge holen
Seiten: ki-vorschlaege, ki-einstellungen

Eine KI mit Bildverständnis schlägt Tags vor. Du brauchst einen eigenen Zugang („bring your own API“).

1. **KI-Einstellungen** im Menü: Anbieter wählen (Mistral, OpenAI, OpenRouter, oder lokal Ollama /
   LM Studio), API-Schlüssel eintragen, **Verbindung testen**. Der Schlüssel bleibt nur in der lokalen
   Datenbank und wird nie wieder angezeigt.
2. **Starten:** Rechtsklick auf einen Ordner im Tree → **✨ KI-Vorschläge holen …**, oder Bilder in
   der Gallery auswählen. **Stoppen** in der Fortschrittsmeldung hält an.
3. **Prüfen:** Unter **KI-Vorschläge** im Menü (die Zahl daneben sind offene Vorschläge) stehen die
   Vorschläge nach Tag. Was nicht passt, abhaken, den Rest **übernehmen**. Vergeben wird nichts von
   selbst.

Neue Tags landen unter `Motiv/…`.

## Bilder vor der KI schützen
Seiten: ki-vorschlaege, ki-einstellungen, ""

- **Gesichtsschutz** (Vorgabe: an): VFS sucht vor dem Senden auf deinem Rechner nach Gesichtern.
  Bilder mit Gesicht gehen nicht hinaus.
- **🔒 Nie an KI senden:** Rechtsklick auf Ordner oder Bild im Tree (oder Auswahl in der Gallery).
  Gilt für alle Benutzer und alles darunter. Das Schloss im Tree zeigt die Sperre.
- **🙂 Nur prüfen:** in der Rückfrage vor einem Lauf. Es wird nichts gesendet, nur geprüft. Danach
  zeigt **📋 Geprüft – würde an die KI gehen** auf der Seite KI-Vorschläge genau, was hinausginge;
  dort kannst du noch sperren.
- Unten auf der Seite KI-Vorschläge („Bilder und KI“): was schon an die KI ging, die Bilder mit
  Gesicht und alle Sperren zum Aufheben.

## Einhängen und Verknüpfungen
Seiten: ""

Hast du denselben Ordner zweimal aufgenommen, einmal allein und einmal als Teil eines größeren
Dateisystems, bietet VFS an, den kleineren **einzuhängen** (Rechtsklick auf das Dateisystem →
**🔗 Einhängen …**).

- Tags, Bewertungen, KI-Vorschläge und Sperren werden zusammengeführt, doppelte Einträge fallen weg.
- Oben im Baum bleibt eine **Verknüpfung 🔗**, die den Ordner im größeren Dateisystem öffnet.
  **Verknüpfung entfernen** nimmt sie weg.
- Die Dateien auf der Platte bleiben unberührt.

## Mehrere Rechner, ein Netzlaufwerk
Seiten: "", filesystem-list

Läuft VFS auf mehreren Rechnern mit demselben Netzlaufwerk, schalte im Dialog des Dateisystems
**Mit anderen Rechnern abgleichen** ein, auf jedem Rechner.

- Tags, Bewertungen, KI-Sperren, Gesichter und KI-Vorschläge gelten dann überall.
- VFS legt dafür auf dem Laufwerk den versteckten Ordner `.vfs` an. Jeder Rechner schreibt dort nur
  seine eigenen Änderungen hinein.
- Andere Rechner übernehmen sie nach etwa einer halben Minute. Änderungen an noch nie eingelesenen
  Ordnern kommen beim Aufklappen.
- Ein neues Dateisystem auf einem Laufwerk, das schon abgeglichen wird, macht automatisch mit.

## Anmeldung und Zugriff
Seiten: login

- **Anmelden** oben rechts, z. B. mit Google. Der erste Admin ist fest eingestellt. Weitere Admins
  vergibt ein Admin unter **Administration**.
- VFS ist **nur im Heimnetz** erreichbar. Von außen (z. B. über eine öffentliche Domain) gibt es
  „Kein Zugriff“, auch mit Anmeldung.

## Updates (Windows-App)
Seiten: updates, aenderungen

Nur für Admins: **Updates** im Menü zeigt, ob es eine neue Version gibt, lädt sie und startet VFS
neu. **Änderungen** unten im Menü zeigt, was jede Version gebracht hat.

## Administration
Seiten: admin

Nur für Admins (Menüpunkt **Administration**):

- **👥 Benutzer:** sperren, entsperren, zum Admin machen.
- **🔑 Anmeldung:** Client-ID und Secret der OAuth-Anbieter.
- **💡 Wünsche (Vikunja):** wohin der Knopf **Das ist doof** die Wünsche schickt. Am einfachsten die
  Adresse des Projekts aus dem Browser ins Feld „Projekt“ einfügen (`…/projects/15/61` → Projekt 15,
  die Vikunja-Adresse kommt mit). Den API-Token legst du in Vikunja unter Einstellungen → API-Tokens an,
  mit den Rechten „Projects → read_one“, „Tasks → create“ und (für den Stand unter „Meine Wünsche“)
  „Tasks → read_one“; er beginnt mit `tk_`. Er bleibt nur in der
  lokalen Datenbank und wird nie wieder angezeigt.

## Etwas ist doof? Meine Wünsche
Seiten: wuensche

Oben rechts **👎 Das ist doof**: kurz aufschreiben, was stört oder fehlt. Der Wunsch landet als
Aufgabe in Vikunja, zusammen mit der Seite, auf der du warst, deinem Namen und der VFS-Version.

Unter **Meine Wünsche** im Menü stehen alle deine Wünsche mit ihrem Stand in Vikunja: *offen*,
*✅ erledigt* oder *gelöscht*. Ein Klick auf die Nummer öffnet den Wunsch in Vikunja. Admins können
mit dem Häkchen **Wünsche aller Benutzer** auch die der anderen sehen.

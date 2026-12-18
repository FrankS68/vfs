package consulting.segieth.vfs.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import consulting.segieth.vfs.ai.AiSuggestionService.PathCount;
import consulting.segieth.vfs.ai.AiSuggestionService.RunResult;
import consulting.segieth.vfs.autotag.AutoTagPartsTestAccess;
import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.domain.TagRepository;
import consulting.segieth.vfs.service.FileSystemService;

/** KI-Vorschläge gegen eine nachgebaute OpenAI-kompatible Schnittstelle und die echte Datenbank. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Transactional
class AiSuggestionServiceTest {

    static final String USER = "frank";

    @Autowired AiSuggestionService ai;
    @Autowired FileSystemService fileSystems;
    @Autowired FileNodeRepository nodes;
    @Autowired TagRepository tags;

    @TempDir Path dir;
    FakeAiServer server;
    final List<Duration> waits = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        server = new FakeAiServer();
        ai.useClient(new VisionClient(), waits::add);
        ai.treatLocalAsRemote(true);
        AiSettings settings = ai.settingsFor(USER);
        settings.setProvider(AiProvider.CUSTOM);
        settings.setBaseUrl(server.baseUrl());
        settings.setModel("test-vision");
        ai.save(settings, "sk-test");
    }

    @AfterEach
    void tearDown() {
        ai.treatLocalAsRemote(false);
        server.close();
    }

    private FileSystem medien() throws Exception {
        copy("kreta.jpg", "Kreta/IMG_0001.jpg");
        copy("ohne-exif.jpg", "Sylt/strand.jpg");
        copy("clip.mp4", "Sylt/clip.mp4");
        FileSystem fs = fileSystems.create("Medien", "Medien", "system", dir.toString(), "", LocalDate.now());
        fileSystems.scanSync(fs);
        fileSystems.scanSync(node("Kreta"));
        fileSystems.scanSync(node("Sylt"));
        return fs;
    }

    private void copy(String fixture, String target) throws Exception {
        Path to = dir.resolve(target);
        Files.createDirectories(to.getParent());
        Files.copy(AutoTagPartsTestAccess.fixture(fixture), to, StandardCopyOption.REPLACE_EXISTING);
    }

    private FileNode node(String relative) {
        return nodes.findByAddress(dir.resolve(relative).toString());
    }

    private Set<String> tagsOf(String relative) {
        return node(relative).getTags().stream().map(Tag::getFullPath).collect(Collectors.toSet());
    }

    @Test
    void vorschlaegeHolenPruefenUndUebernehmen() throws Exception {
        Tag urlaub = tags.save(new Tag("Urlaub", null, USER, false));
        tags.save(new Tag("Kreta", urlaub, USER, false));
        FileSystem fs = medien();
        server.always(200, FakeAiServer.completion(
                "{\"tags\": [\"Strand\", \"urlaub/kreta\", \"Datum/2019\", \"Motiv/Strand\"]}"));

        List<Long> ids = ai.candidates(fs, USER, false);
        assertEquals(2, ids.size(), "zwei Bilder, das Video nicht");
        List<String> progress = new ArrayList<>();
        RunResult result = ai.suggest(ids, USER, progress::add);

        assertEquals(2, result.asked());
        assertEquals(4, result.suggestions());
        assertNull(result.abortReason());
        assertEquals(List.of("1 / 2 Bilder …", "2 / 2 Bilder …"), progress);

        FakeAiServer.Request request = server.requests.get(0);
        assertEquals("/v1/chat/completions", request.path());
        assertEquals("Bearer sk-test", request.authorization());
        assertTrue(request.body().contains("\"model\":\"test-vision\""));
        assertTrue(request.body().contains("data:image/jpeg;base64,"));
        assertTrue(request.body().contains("- Urlaub/Kreta"), "vorhandene Tags gehen mit");
        assertTrue(server.requests.get(1).body().contains("- Motiv/Strand"),
                "beim zweiten Bild kennt die KI den eigenen Vorschlag schon");

        assertEquals(List.of(new PathCount("Motiv/Strand", 2, false), new PathCount("Urlaub/Kreta", 2, true)),
                ai.openByPath(USER));
        assertEquals(List.of("Motiv/Strand", "Urlaub/Kreta"), ai.openFor(node("Kreta/IMG_0001.jpg").getId(), USER));
        assertTrue(tagsOf("Kreta/IMG_0001.jpg").isEmpty(), "noch nichts vergeben");

        // Strand passt nur beim Sylt-Bild
        Long kreta = node("Kreta/IMG_0001.jpg").getId(), sylt = node("Sylt/strand.jpg").getId();
        assertEquals(1, ai.accept(USER, "Motiv/Strand", List.of(sylt), false));
        assertEquals(1, ai.reject(USER, "Motiv/Strand", List.of(kreta)));
        assertEquals(Set.of("Motiv/Strand"), tagsOf("Sylt/strand.jpg"));
        assertEquals(USER, tags.findRootTagByNameAndOwnerUserId("Motiv", USER).orElseThrow().getOwnerUserId());
        assertEquals(List.of(new PathCount("Urlaub/Kreta", 2, true)), ai.openByPath(USER));

        // vorhandener Tag wird wiederverwendet, nicht doppelt angelegt
        long tagCount = tags.count();
        assertEquals(1, ai.accept(USER, "Urlaub/Kreta", List.of(kreta), false));
        assertEquals(tagCount, tags.count());
        assertEquals(Set.of("Urlaub/Kreta"), tagsOf("Kreta/IMG_0001.jpg"));
        assertEquals(1, ai.countOpen(USER));

        // ein zweiter Lauf fragt nur auf Wunsch und schlägt Verworfenes und Vergebenes nicht wieder vor
        assertTrue(ai.candidates(fs, USER, false).isEmpty(), "schon angesehen");
        RunResult again = ai.suggest(ai.candidates(fs, USER, true), USER, p -> {});
        assertEquals(2, again.asked());
        assertEquals(0, again.suggestions());
        assertEquals(1, ai.countOpen(USER));
    }

    @Test
    void falscherSchluesselBrichtSofortAb() throws Exception {
        FileSystem fs = medien();
        server.always(401, "{\"message\":\"Unauthorized\"}");

        RunResult result = ai.suggest(ai.candidates(fs, USER, false), USER, p -> {});

        assertEquals(0, result.asked());
        assertTrue(result.abortReason().contains("ungültig"), result.abortReason());
        assertEquals(1, server.requests.size(), "nach dem ersten 401 keine weitere Anfrage");
        assertEquals(2, ai.candidates(fs, USER, false).size(), "nichts als angesehen gemerkt");
    }

    @Test
    void zuVieleAnfragenWirdAbgewartet() throws Exception {
        FileSystem fs = medien();
        server.then(429, "{\"message\":\"Requests rate limit exceeded\"}", "3")
              .then(429, "{}")
              .always(200, FakeAiServer.completion("{\"tags\":[\"Hund\"]}"));

        RunResult result = ai.suggest(ai.candidates(fs, USER, false), USER, p -> {});

        assertEquals(2, result.asked());
        assertEquals(List.of(Duration.ofSeconds(3), Duration.ofSeconds(4)), waits,
                "erst Retry-After des Servers, dann eigene Wartezeit");
        assertEquals(List.of(new PathCount("Motiv/Hund", 2, false)), ai.openByPath(USER));
    }

    @Test
    void reasoningModellOhneTemperature() throws Exception {
        FileSystem fs = medien();
        server.then(400, "{\"object\":\"error\",\"message\":\"temperature is controlled by reasoning_effort for this model; omit it\"}")
              .always(200, FakeAiServer.completion("{\"tags\":[\"Boot\"]}"));

        RunResult result = ai.suggest(ai.candidates(fs, USER, false), USER, p -> {});

        assertNull(result.abortReason(), result.abortReason());
        assertEquals(2, result.asked());
        assertEquals(3, server.requests.size(), "einmal abgelehnt, dann ohne temperature");
        assertTrue(server.requests.get(0).body().contains("\"temperature\""));
        assertFalse(server.requests.get(1).body().contains("temperature"));
        assertFalse(server.requests.get(2).body().contains("temperature"), "für dieses Modell gemerkt");
    }

    @Test
    void modellOhneBildverstaendnisBrichtAb() throws Exception {
        FileSystem fs = medien();
        server.always(400, "{\"error\":{\"message\":\"This model does not support image input\"}}");

        RunResult result = ai.suggest(ai.candidates(fs, USER, false), USER, p -> {});

        assertEquals(0, result.asked());
        assertTrue(result.abortReason().contains("does not support image input"), result.abortReason());
        assertFalse(ai.isRunning());
    }

    @Test
    void bilderMitGesichternBleibenHier() throws Exception {
        FileSystem fs = medien();
        Path leute = dir.resolve("Leute/astronaut.jpg");
        Files.createDirectories(leute.getParent());
        Files.copy(Path.of(getClass().getResource("/ai/astronaut.jpg").toURI()), leute);
        fileSystems.scanSync(fs);
        fileSystems.scanSync(node("Leute"));
        server.always(200, FakeAiServer.completion("{\"tags\":[\"Strand\"]}"));

        RunResult result = ai.suggest(ai.candidates(fs, USER, false), USER, p -> {});

        assertEquals(2, result.asked(), "Kreta und Sylt");
        assertEquals(1, result.faces());
        assertEquals(2, server.requests.size(), "das Bild mit Gesicht ging nicht hinaus");
        assertTrue(result.summary().contains("1 Bild mit Gesichtern nicht gesendet"), result.summary());
        assertTrue(ai.candidates(fs, USER, false).isEmpty(), "auch das Gesicht gilt als angesehen");

        // zurückgehaltene anzeigen und gleich sperren
        Long astronaut = node("Leute/astronaut.jpg").getId();
        assertEquals(List.of(astronaut), ai.heldBackForFaces(USER).stream().map(FileNode::getId).toList());
        assertEquals(List.of(astronaut), ai.heldBackForFaces("jemand-anders").stream().map(FileNode::getId).toList(),
                "das Gesicht gilt für alle, wie die Sperren");
        assertEquals(1, ai.lockAll(List.of(astronaut), USER));
        assertEquals(0, ai.lockAll(List.of(astronaut), USER), "schon gesperrt");
        assertTrue(ai.heldBackForFaces(USER).isEmpty(), "gesperrte stehen unter den Sperren");
        assertEquals(1, ai.locked().size());
        assertTrue(ai.locked().get(0).isImage());
        assertEquals(astronaut, ai.locked().get(0).node().getId());
        assertEquals(1, ai.unlockAll(List.of(astronaut)));
        assertEquals(1, ai.heldBackForFaces(USER).size());

        // Gegenstück: was an die KI ging (kein Gesicht, nicht gesperrt); ein übersehenes nachträglich sperren
        Long kreta = node("Kreta/IMG_0001.jpg").getId(), sylt = node("Sylt/strand.jpg").getId();
        assertEquals(List.of(kreta, sylt), ai.sentToAi(USER).stream().map(FileNode::getId).toList());
        ai.lockAll(List.of(sylt), USER);
        assertEquals(List.of(kreta), ai.sentToAi(USER).stream().map(FileNode::getId).toList());
        ai.unlockAll(List.of(sylt));

        // nur wer den Schutz ausschaltet, schickt es
        AiSettings settings = ai.settingsFor(USER);
        settings.setProtectFaces(false);
        ai.save(settings, null);
        RunResult without = ai.suggest(ai.candidates(node("Leute"), USER, true), USER, p -> {});
        assertEquals(1, without.asked());
        assertEquals(0, without.faces());
        assertEquals(3, server.requests.size());

        // ein Modell auf diesem Rechner bekommt es mit Schutz auch: hinaus geht da nichts
        settings.setProtectFaces(true);
        ai.save(settings, null);
        ai.treatLocalAsRemote(false);
        assertEquals(0, ai.suggest(ai.candidates(node("Leute"), USER, true), USER, p -> {}).faces());
        assertEquals(4, server.requests.size());
    }

    @Test
    void vorDemLaufPruefenOhneZuSenden() throws Exception {
        FileSystem fs = medien();
        Path leute = dir.resolve("Leute/astronaut.jpg");
        Files.createDirectories(leute.getParent());
        Files.copy(Path.of(getClass().getResource("/ai/astronaut.jpg").toURI()), leute);
        fileSystems.scanSync(fs);
        fileSystems.scanSync(node("Leute"));
        Long kreta = node("Kreta/IMG_0001.jpg").getId(), sylt = node("Sylt/strand.jpg").getId();
        Long astronaut = node("Leute/astronaut.jpg").getId();
        assertTrue(ai.wouldBeSent(USER).isEmpty(), "noch nichts geprüft");

        List<String> progress = new ArrayList<>();
        AiSuggestionService.CheckResult check = ai.check(ai.candidates(fs, USER, false), progress::add);

        assertEquals(3, check.checked());
        assertEquals(2, check.clear());
        assertEquals(1, check.faces());
        assertTrue(server.requests.isEmpty(), "nichts gesendet");
        assertTrue(check.summary().contains("Nichts gesendet"), check.summary());
        assertEquals("prüfe 1 / 3 Bilder …", progress.get(0));
        assertEquals(List.of(kreta, sylt), ai.wouldBeSent(USER).stream().map(FileNode::getId).toList());
        assertEquals(List.of(astronaut), ai.heldBackForFaces(USER).stream().map(FileNode::getId).toList());
        assertEquals(3, ai.candidates(fs, USER, false).size(), "geprüft ist nicht angesehen");

        // was nicht hinaus soll, sperren; dann senden: nur der Rest geht, das Gesicht bleibt hier
        ai.lockAll(List.of(sylt), USER);
        assertEquals(List.of(kreta), ai.wouldBeSent(USER).stream().map(FileNode::getId).toList());
        server.always(200, FakeAiServer.completion("{\"tags\":[\"Berge\"]}"));
        RunResult run = ai.suggest(ai.candidates(fs, USER, false), USER, p -> {});
        assertEquals(1, run.asked());
        assertEquals(1, run.faces());
        assertEquals(1, server.requests.size());
        assertTrue(ai.wouldBeSent(USER).isEmpty(), "gesendet");
        assertEquals(List.of(kreta), ai.sentToAi(USER).stream().map(FileNode::getId).toList());
    }

    @Test
    void gesperrtesGehtNieHinaus() throws Exception {
        FileSystem fs = medien();
        FileNode sylt = node("Sylt"), kreta = node("Kreta/IMG_0001.jpg");
        List<Long> all = ai.candidates(fs, USER, false);
        assertEquals(2, all.size());

        ai.lock(sylt, USER);
        ai.lock(sylt, USER); // doppelt schadet nicht
        assertEquals(1, ai.allLocks().size());
        assertEquals(List.of(kreta.getId()), ai.candidates(fs, USER, false), "Sylt samt Inhalt gesperrt");
        assertTrue(ai.candidates(sylt, USER, true).isEmpty(), "Lauf im gesperrten Ordner selbst");
        assertEquals(sylt.getAddress(), ai.lockFor(node("Sylt/strand.jpg")).getAddress(), "geerbt");
        assertEquals(List.of(kreta.getId()),
                ai.candidates(List.of(kreta, node("Sylt/strand.jpg")), USER, false), "Auswahl in der Galerie");

        // auch was schon ausgewählt war, als gesperrt wurde, geht nicht hinaus
        server.always(200, FakeAiServer.completion("{\"tags\":[\"Strand\"]}"));
        ai.lock(kreta, USER);
        RunResult result = ai.suggest(all, USER, p -> {});
        assertEquals(0, result.asked());
        assertEquals(2, result.locked());
        assertTrue(server.requests.isEmpty());
        assertTrue(result.summary().contains("2 gesperrt"), result.summary());

        assertFalse(ai.unlock(node("Sylt/strand.jpg")), "keine eigene Sperre");
        assertTrue(ai.unlock(sylt));
        assertEquals(List.of(node("Sylt/strand.jpg").getId()), ai.candidates(fs, USER, false));
    }

    @Test
    void schluesselBleibtBeimSpeichernOhneNeuenStehen() {
        AiSettings s = ai.settingsFor(USER);
        s.setModel("anderes");
        ai.save(s, "  ");
        assertTrue(ai.settingsFor(USER).hasApiKey());
        assertEquals("sk-test", ai.settingsFor(USER).toConfig().apiKey());
        ai.forgetApiKey(USER);
        assertFalse(ai.settingsFor(USER).hasApiKey());
    }
}

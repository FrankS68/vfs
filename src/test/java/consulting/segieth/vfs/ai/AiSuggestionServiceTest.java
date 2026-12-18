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
        AiSettings settings = ai.settingsFor(USER);
        settings.setProvider(AiProvider.CUSTOM);
        settings.setBaseUrl(server.baseUrl());
        settings.setModel("test-vision");
        ai.save(settings, "sk-test");
    }

    @AfterEach
    void tearDown() {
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
    void modellOhneBildverstaendnisBrichtAb() throws Exception {
        FileSystem fs = medien();
        server.always(400, "{\"error\":{\"message\":\"This model does not support image input\"}}");

        RunResult result = ai.suggest(ai.candidates(fs, USER, false), USER, p -> {});

        assertEquals(0, result.asked());
        assertTrue(result.abortReason().contains("does not support image input"), result.abortReason());
        assertFalse(ai.isRunning());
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

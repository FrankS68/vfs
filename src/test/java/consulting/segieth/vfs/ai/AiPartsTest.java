package consulting.segieth.vfs.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.time.Duration;
import java.util.List;

import java.util.Set;

import org.junit.jupiter.api.Test;

import consulting.segieth.vfs.ai.VisionClient.AiException;
import consulting.segieth.vfs.autotag.AutoTagPartsTestAccess;

/** Bausteine der KI-Vorschläge ohne Datenbank. */
class AiPartsTest {

    private static final List<String> VOCABULARY = List.of("Motiv/Strand", "Urlaub/Kreta", "Familie/Oma", "Tiere/Hund");

    @Test
    void antwortWirdZuTagPfaden() {
        assertEquals(List.of("Motiv/Strand", "Urlaub/Kreta", "Motiv/Sonnenuntergang"),
                SuggestionPrompt.parse("{\"tags\": [\"strand\", \"urlaub / kreta\", \"Sonnenuntergang\"]}", VOCABULARY, 5),
                "vorhandene in ihrer Schreibweise, ein einzelnes Wort passt auf den letzten Teil, Neues unter Motiv/");
        assertEquals(List.of("Tiere/Hund", "Motiv/Wiese"),
                SuggestionPrompt.parse("```json\n{\"tags\":[\"Hund\",\"Datum/2019\",\"Ort/Kreta\",\"wiese\",\"Hund\"]}\n```",
                        VOCABULARY, 5),
                "Codeblock, Metadaten-Zweige raus, Doppelte raus");
        assertEquals(List.of("Motiv/Strand", "Urlaub/Kreta"),
                SuggestionPrompt.parse("Gern! [\"Strand\", \"Urlaub\\\\Kreta\", \"Hund\"]", VOCABULARY, 2),
                "nackte Liste, Backslash, höchstens 2");
        assertEquals(List.of("Reisen/Berge"), SuggestionPrompt.parse("{\"tags\":[\"Reisen/Berge\"]}", VOCABULARY, 5),
                "neuer Pfad bleibt, wie er ist");
        assertEquals(List.of(), SuggestionPrompt.parse("Ich sehe einen Strand.", VOCABULARY, 5));
        assertEquals(List.of(), SuggestionPrompt.parse("{\"tags\": \"kaputt", VOCABULARY, 5));
    }

    @Test
    void frageNenntVokabularOhneMetadatenZweige() {
        List<String> vocab = SuggestionPrompt.vocabulary(List.of("Urlaub/Kreta", "Datum/2019", "Ort/Griechenland",
                "Kamera/Canon", "Ordner/Kreta", "Musik/Genre/Punk", "Stichwort/Strand", "Urlaub/Kreta", "familie"));
        assertEquals(List.of("familie", "Stichwort/Strand", "Urlaub/Kreta"), vocab);
        String q = SuggestionPrompt.question(vocab, 4);
        assertTrue(q.contains("bis zu 4"));
        assertTrue(q.contains("- Urlaub/Kreta\n"));
        assertTrue(SuggestionPrompt.question(List.of(), 3).contains("noch keine"));
    }

    @Test
    void adresseUndLokal() {
        assertEquals("https://api.mistral.ai/v1/chat/completions",
                new AiConfig("https://api.mistral.ai/v1/", "m", "k").endpoint());
        assertEquals("http://x/v1/chat/completions", new AiConfig("http://x/v1/chat/completions", "m", null).endpoint());
        assertEquals("api.mistral.ai", new AiConfig("https://api.mistral.ai/v1", "m", null).host());
        assertTrue(new AiConfig("http://localhost:11434/v1", "gemma3", null).isLocal());
        assertTrue(new AiConfig("http://127.0.0.1:1234/v1", "x", null).isLocal());
        assertFalse(new AiConfig("https://api.openai.com/v1", "x", null).isLocal());
        assertFalse(new AiConfig("https://api.mistral.ai/v1", "m", "geheim").toString().contains("geheim"),
                "Schlüssel nie in toString");
    }

    @Test
    void einstellungenVollstaendig() {
        AiSettings s = new AiSettings("u");
        assertFalse(s.isComplete(), "Mistral braucht einen Schlüssel");
        s.setApiKey("k");
        assertTrue(s.isComplete());
        AiSettings ollama = new AiSettings("u");
        ollama.setProvider(AiProvider.OLLAMA);
        ollama.setBaseUrl(AiProvider.OLLAMA.baseUrl());
        ollama.setModel(AiProvider.OLLAMA.model());
        assertTrue(ollama.isComplete(), "lokal ohne Schlüssel");
    }

    @Test
    void anfrageIstOpenAiKompatibel() {
        String body = VisionClient.body(new AiConfig("http://x/v1", " pixtral-12b ", null), "sys", "frage", new byte[] {1, 2, 3});
        assertTrue(body.contains("\"model\":\"pixtral-12b\""));
        assertTrue(body.contains("\"role\":\"system\",\"content\":\"sys\""));
        assertTrue(body.contains("{\"type\":\"text\",\"text\":\"frage\"}"));
        assertTrue(body.contains("{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/jpeg;base64,AQID\"}}"));
    }

    @Test
    void reasoningModelle() {
        assertEquals("temperature", VisionClient.rejectedParam(
                "api.mistral.ai lehnt die Anfrage ab (400): temperature is controlled by reasoning_effort for this model; omit it",
                Set.of()));
        assertNull(VisionClient.rejectedParam("… temperature …", Set.of("temperature")), "schon weggelassen");
        assertEquals("max_tokens", VisionClient.rejectedParam(
                "Unsupported parameter: 'max_tokens' is not supported with this model.", Set.of()));
        assertNull(VisionClient.rejectedParam("This model does not support image input", Set.of()));

        String body = VisionClient.body(new AiConfig("http://x/v1", "m", null), "s", "f", new byte[] {1}, Set.of("temperature"));
        assertFalse(body.contains("temperature"));
        assertTrue(body.contains("\"max_tokens\":" + VisionClient.MAX_TOKENS));

        // Mistral-Reasoning: erst „thinking“, dann die eigentliche Antwort
        AiConfig c = new AiConfig("https://api.mistral.ai/v1", "m", "k");
        assertEquals("{\"tags\":[\"Boot\"]}", VisionClient.answer(c, 200,
                "{\"choices\":[{\"message\":{\"content\":[{\"type\":\"thinking\",\"thinking\":[{\"type\":\"text\","
                        + "\"text\":\"Ich sehe ein Boot\"}]},{\"type\":\"text\",\"text\":\"{\\\"tags\\\":[\\\"Boot\\\"]}\"}]}}]}",
                null));
    }

    @Test
    void antwortenUndFehlerDesServers() {
        AiConfig c = new AiConfig("https://api.mistral.ai/v1", "m", "k");
        assertEquals("{\"tags\":[]}", VisionClient.answer(c, 200, FakeAiServer.completion("{\"tags\":[]}"), null));
        assertEquals("ab", VisionClient.answer(c, 200,
                "{\"choices\":[{\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"a\"},{\"type\":\"text\",\"text\":\"b\"}]}}]}", null),
                "Antwort in Teilen");

        AiException auth = assertThrows(AiException.class, () -> VisionClient.answer(c, 401, "{\"message\":\"Unauthorized\"}", null));
        assertEquals(AiException.Kind.AUTH, auth.kind());
        assertTrue(auth.getMessage().contains("api.mistral.ai"));

        AiException rate = assertThrows(AiException.class, () -> VisionClient.answer(c, 429, "{}", "7"));
        assertEquals(AiException.Kind.RATE_LIMIT, rate.kind());
        assertEquals(Duration.ofSeconds(7), rate.retryAfter().orElseThrow());

        AiException model = assertThrows(AiException.class, () -> VisionClient.answer(c, 400,
                "{\"object\":\"error\",\"message\":\"Invalid model: gibtsnicht\"}", null));
        assertEquals(AiException.Kind.REJECTED, model.kind());
        assertTrue(model.getMessage().contains("Invalid model: gibtsnicht"), model.getMessage());

        assertEquals(AiException.Kind.TEMPORARY,
                assertThrows(AiException.class, () -> VisionClient.answer(c, 503, "down", null)).kind());
        assertEquals(AiException.Kind.REJECTED,
                assertThrows(AiException.class, () -> VisionClient.answer(c, 200, "<html>", null)).kind());
    }

    @Test
    void vorschaubildKleinUndGedreht() throws Exception {
        BufferedImage wide = new BufferedImage(2000, 1000, BufferedImage.TYPE_INT_RGB);
        BufferedImage small = PreviewImage.scale(wide);
        assertEquals(PreviewImage.MAX_SIDE, small.getWidth());
        assertEquals(PreviewImage.MAX_SIDE / 2, small.getHeight());
        BufferedImage turned = PreviewImage.rotate(small, 6);
        assertEquals(small.getHeight(), turned.getWidth(), "Hochkant-Foto vom Handy");
        assertEquals(small.getWidth(), turned.getHeight());
        assertEquals(small, PreviewImage.rotate(small, 1));

        byte[] jpeg = PreviewImage.of(AutoTagPartsTestAccess.fixture("kreta.jpg"));
        assertTrue(jpeg != null && jpeg.length > 100 && (jpeg[0] & 0xff) == 0xff && (jpeg[1] & 0xff) == 0xd8);
        assertTrue(PreviewImage.testImage().length > 100);
    }

    @Test
    void sperreGiltFuerOrdnerUndDarunter() {
        assertTrue(AiLock.isUnder("C:\\Bilder\\Familie", "C:\\Bilder\\Familie"));
        assertTrue(AiLock.isUnder("C:\\Bilder\\Familie", "C:\\Bilder\\Familie\\2019\\a.jpg"));
        assertFalse(AiLock.isUnder("C:\\Bilder\\Familie", "C:\\Bilder\\Familienfest\\a.jpg"), "nur ganze Ordnernamen");
        assertTrue(AiLock.isUnder("/home/f/Bilder/", "/home/f/Bilder/x.jpg"));
        assertFalse(AiLock.isUnder("/home/f/Bilder/x.jpg", "/home/f/Bilder/x.jpg2"));
        AiLock lock = new AiLock("sys", "/home/f/Bilder", "frank");
        assertTrue(lock.covers("sys", "/home/f/Bilder/a/b.jpg"));
        assertFalse(lock.covers("anderes", "/home/f/Bilder/a/b.jpg"), "anderes Dateisystem");
    }
}

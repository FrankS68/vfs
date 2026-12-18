package consulting.segieth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesktopSetupTest {

    @TempDir
    Path home;

    @Test
    void ersterStartLegtOrdnerUndVorlageAn() throws Exception {
        assertEquals(DesktopSetup.Result.CREATED, DesktopSetup.prepare(home, false));

        assertTrue(Files.isDirectory(home.resolve("data")));
        assertTrue(Files.isDirectory(home.resolve("logs")));
        Path config = DesktopSetup.configFile(home);
        assertTrue(Files.readString(config, StandardCharsets.ISO_8859_1).contains("registration.google.client-id"));
        // Vorlage hat leere client-id: beim nächsten Start noch nicht startklar
        assertEquals(DesktopSetup.Result.INCOMPLETE, DesktopSetup.prepare(home, false));
    }

    @Test
    void eingetragenerProviderIstStartklar() throws Exception {
        DesktopSetup.prepare(home, false);
        Path config = DesktopSetup.configFile(home);
        Files.writeString(config, """
                spring.security.oauth2.client.registration.google.client-id=
                #spring.security.oauth2.client.registration.github.client-id=abc
                spring.security.oauth2.client.registration.azure.client-id = 123-456
                spring.security.oauth2.client.registration.azure.client-secret=geheim
                """, StandardCharsets.ISO_8859_1);

        assertEquals(List.of("azure"), DesktopSetup.configuredProviders(config));
        assertEquals(DesktopSetup.Result.READY, DesktopSetup.prepare(home, false));
        assertTrue(Files.readString(config).contains("geheim"), "vorhandene Datei bleibt unverändert");
    }

    @Test
    void providerAusDerAdministrationReicht() throws Exception {
        Files.createDirectories(home.resolve("config"));
        Files.writeString(DesktopSetup.credentialsFile(home),
                "spring.security.oauth2.client.registration.gitlab.client-id=abc\n", StandardCharsets.ISO_8859_1);

        assertEquals(DesktopSetup.Result.READY, DesktopSetup.prepare(home, false));
        assertFalse(Files.exists(DesktopSetup.configFile(home)), "keine Vorlage nötig");
    }

    @Test
    void meldungNenntDatei() {
        Path config = DesktopSetup.configFile(home);
        String text = DesktopSetup.message(DesktopSetup.Result.CREATED, config);
        assertTrue(text.contains(config.toString()));
        assertTrue(text.contains("Erster Start"));
    }

    @Test
    void eingebauterLoginBrauchtKeineDatei() throws Exception {
        assertEquals(DesktopSetup.Result.READY, DesktopSetup.prepare(home, true));
        assertTrue(Files.isDirectory(home.resolve("data")));
        assertFalse(Files.exists(DesktopSetup.configFile(home)));
    }

    @Test
    void eingebauterLoginNurMitIdUndSecret() {
        assertTrue(DesktopSetup.login(props("id.apps.googleusercontent.com", "GOCSPX-abc")).isPresent());
        assertTrue(DesktopSetup.login(props("id", "")).isEmpty());
        assertTrue(DesktopSetup.login(props("id", "@vfs.google.client-secret@")).isEmpty());
        assertTrue(DesktopSetup.login(props("id", "%GOOGLE_DESKTOP_CLIENT_SECRET%")).isEmpty());

        var spring = DesktopSetup.googleProperties(new DesktopSetup.Login("id", "geheim"));
        assertEquals("id", spring.get("spring.security.oauth2.client.registration.google.client-id"));
        assertEquals("geheim", spring.get("spring.security.oauth2.client.registration.google.client-secret"));
    }

    @Test
    void gebauteResourceHatDieClientId() throws Exception {
        Properties p = new Properties();
        try (var in = DesktopSetup.class.getResourceAsStream(DesktopSetup.BUILT_IN_LOGIN)) {
            p.load(in);
        }
        assertTrue(p.getProperty("google.client-id").endsWith(".apps.googleusercontent.com"));
    }

    private static Properties props(String id, String secret) {
        Properties p = new Properties();
        p.setProperty("google.client-id", id);
        p.setProperty("google.client-secret", secret);
        return p;
    }
}

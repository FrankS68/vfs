package consulting.segieth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesktopSetupTest {

    @TempDir
    Path home;

    @Test
    void ersterStartLegtOrdnerUndVorlageAn() throws Exception {
        assertEquals(DesktopSetup.Result.CREATED, DesktopSetup.prepare(home));

        assertTrue(Files.isDirectory(home.resolve("data")));
        assertTrue(Files.isDirectory(home.resolve("logs")));
        Path config = DesktopSetup.configFile(home);
        assertTrue(Files.readString(config, StandardCharsets.ISO_8859_1).contains("registration.google.client-id"));
        // Vorlage hat leere client-id: beim nächsten Start noch nicht startklar
        assertEquals(DesktopSetup.Result.INCOMPLETE, DesktopSetup.prepare(home));
    }

    @Test
    void eingetragenerProviderIstStartklar() throws Exception {
        DesktopSetup.prepare(home);
        Path config = DesktopSetup.configFile(home);
        Files.writeString(config, """
                spring.security.oauth2.client.registration.google.client-id=
                #spring.security.oauth2.client.registration.github.client-id=abc
                spring.security.oauth2.client.registration.azure.client-id = 123-456
                spring.security.oauth2.client.registration.azure.client-secret=geheim
                """, StandardCharsets.ISO_8859_1);

        assertEquals(List.of("azure"), DesktopSetup.configuredProviders(config));
        assertEquals(DesktopSetup.Result.READY, DesktopSetup.prepare(home));
        assertTrue(Files.readString(config).contains("geheim"), "vorhandene Datei bleibt unverändert");
    }

    @Test
    void meldungNenntDatei() {
        Path config = DesktopSetup.configFile(home);
        String text = DesktopSetup.message(DesktopSetup.Result.CREATED, config);
        assertTrue(text.contains(config.toString()));
        assertTrue(text.contains("Erster Start"));
    }
}

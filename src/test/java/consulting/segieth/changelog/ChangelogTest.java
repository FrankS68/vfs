package consulting.segieth.changelog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import consulting.segieth.changelog.Changelog.Section;

class ChangelogTest {

    private static final String INSTALLIERT = """
            # Änderungen

            Einleitung, wird nicht angezeigt.

            ## Unveröffentlicht

            ## 1.0.0 – 2026-12-17

            ### Neu

            - Videos
            """;

    @Test
    void abschnitteMitVersion() {
        Changelog log = Changelog.parse(INSTALLIERT.replace("\n", "\r\n"));

        assertEquals(2, log.sections().size());
        Section unreleased = log.sections().get(0);
        assertTrue(unreleased.unreleased());
        assertTrue(unreleased.isEmpty());
        Section release = log.version("1.0.0").orElseThrow();
        assertEquals("1.0.0 – 2026-12-17", release.heading());
        assertEquals("### Neu\n\n- Videos", release.body());
        assertEquals(List.of(release), log.nonEmpty());
        assertFalse(log.version("1.0").isPresent());
        assertNull(log.sections().get(0).version());
    }

    @Test
    void updateZeigtNurNeuesUndGeaendertes() {
        Changelog installed = Changelog.parse(INSTALLIERT);
        Changelog newer = Changelog.parse("""
                ## Unveröffentlicht

                - Seite Änderungen

                ## 1.0.0 – 2026-12-17

                ### Neu

                - Videos
                """);

        List<Section> fresh = installed.newIn(newer);

        assertEquals(1, fresh.size());
        assertTrue(fresh.get(0).unreleased());
        assertEquals("- Seite Änderungen", fresh.get(0).body());
        assertEquals(List.of(), installed.newIn(installed));
    }

    @Test
    void imJarEnthalten() {
        Changelog bundled = Changelog.bundled();
        assertTrue(bundled.version("1.0.0").isPresent(), "CHANGELOG.md liegt im Klassenpfad");
    }
}

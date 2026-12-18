package consulting.segieth.vfs.autotag;

import java.net.URISyntaxException;
import java.nio.file.Path;

/** Testdateien aus {@code src/test/resources/autotag} für Tests anderer Pakete. */
public final class AutoTagPartsTestAccess {
    private AutoTagPartsTestAccess() {}

    public static Path fixture(String name) throws URISyntaxException {
        return AutoTagPartsTest.fixture(name);
    }
}

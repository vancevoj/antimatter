package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EarlySettingsTest {
    @Test
    void theGameFolderMayHoldSpaces() {
        assertEquals(Path.of("/Users/a b/Library/Application Support/minecraft"),
                EarlySettings.gameDir("some.Main --username x --gameDir /Users/a b/Library/Application Support/minecraft --assetsDir /Users/a b/assets"));
        assertEquals(Path.of("C:\\Users\\Ann Lee\\.minecraft"), EarlySettings.gameDir("some.Main --gameDir C:\\Users\\Ann Lee\\.minecraft"));
        assertNull(EarlySettings.gameDir("some.Main --username x"));
        assertNull(EarlySettings.gameDir(""));
    }
}

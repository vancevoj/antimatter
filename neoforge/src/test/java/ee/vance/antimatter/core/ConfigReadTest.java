package ee.vance.antimatter.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The settings file as Windows editors leave it behind. */
class ConfigReadTest {
    @TempDir
    Path tmp;

    @Test
    void aMarkInFrontAndForeignLettersDoNotLoseTheFile() throws Exception {
        Path f = tmp.resolve("antimatter.properties");
        Files.writeString(f, "\uFEFF# antimatter config format 2\r\nrender.scale=true\r\n");
        assertEquals("# antimatter config format 2\r\nrender.scale=true\r\n", Config.read(f));
        Files.write(f, "# f\u00fcr mich\nrender.scale=true\n".getBytes(StandardCharsets.ISO_8859_1));
        assertEquals("# f\uFFFDr mich\nrender.scale=true\n", Config.read(f));
    }

    @Test
    void theOldSettingsStayWhenTheNewOnesCannotBeWritten() throws Exception {
        Path f = tmp.resolve("antimatter.properties");
        Config.write(f, "first\n");
        Config.write(f, "second\n");
        assertEquals("second\n", Files.readString(f));
        Files.createDirectory(tmp.resolve("antimatter.properties." + ProcessHandle.current().pid() + ".new")); // stands for a full disk: nothing new can be written
        assertThrows(java.io.IOException.class, () -> Config.write(f, "third\n"));
        assertEquals("second\n", Files.readString(f));
        try (var all = Files.list(tmp)) {
            assertEquals(1, all.count());
        }
    }
}

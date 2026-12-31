package ee.vance.antimatter.capes;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class CapeProtocolTest {
    private static final String CHALLENGE = "a".repeat(64);
    private static final String TICKET = "d".repeat(64);

    private static byte[] reply(String key, String value) {
        return ("{\"" + key + "\":\"" + value + "\"}").getBytes(StandardCharsets.UTF_8);
    }

    @Test void matchesWebsiteVectors() {
        assertEquals("8feb290e7ab3f9c73dba87d3b6e4297cdb4c85734faa3ffa2bd5a8c4659b0154",
                CapeProtocol.designKey(UUID.fromString("123e4567-e89b-42d3-a456-426614174000")));
        assertEquals("7265c6473a79761e0a6ece604c6e96466c07b21f", CapeProtocol.serverId(CHALLENGE, "b".repeat(32)));
    }

    @Test void joinBeforeVerifyAndOnlySendPublicFields() throws Exception {
        var joined = new AtomicReference<String>();
        var link = CapeProtocol.editor("Demo_7", joined::set, (route, body) -> {
            if (route.equals("challenge")) {
                assertEquals("{}", body);
                assertNull(joined.get());
                return reply("challenge", CHALLENGE);
            }
            assertEquals("verify", route);
            var fields = JsonParser.parseString(body).getAsJsonObject();
            assertEquals(Set.of("challenge","username","nonce"), fields.keySet());
            assertEquals("Demo_7", fields.get("username").getAsString());
            assertEquals(CHALLENGE, fields.get("challenge").getAsString());
            String nonce = fields.get("nonce").getAsString();
            assertTrue(nonce.matches("[0-9a-f]{32}"));
            assertEquals(CapeProtocol.serverId(CHALLENGE, nonce), joined.get());
            return reply("ticket", TICKET);
        });
        assertEquals("https://vancevoj.com/capes#ticket=" + TICKET, link.toASCIIString());
        assertNull(link.getQuery());
    }

    @Test void rejectUntrustedInputsAndRefusedProof() {
        assertThrows(IOException.class, () -> CapeProtocol.editor("a\",", s -> fail(), (route, body) -> fail()));
        assertThrows(IOException.class, () -> CapeProtocol.editor("Player", s -> fail(),
                (route, body) -> reply("challenge", "https://invalid.example/")));
        assertThrows(IOException.class, () -> CapeProtocol.editor("Player", s -> { throw new IOException(); },
                (route, body) -> {
                    assertEquals("challenge", route);
                    return reply(route, CHALLENGE);
                }));
        assertThrows(IOException.class, () -> CapeProtocol.editor("Player", s -> {},
                (route, body) -> route.equals("challenge") ? reply(route, CHALLENGE) : reply("ticket", TICKET + "?redirect")));
    }

    @Test void mapFrontBackEdgesAndColorOrder() {
        byte[] data = new byte[1024];
        for (int i = 0; i < 256; i++) {
            data[i * 4] = (byte) (i % 16);
            data[i * 4 + 1] = (byte) (i / 16);
            data[i * 4 + 2] = 99;
            data[i * 4 + 3] = -1;
        }
        int[] atlas = CapePixels.atlas(data);
        assertEquals(64 * 32, atlas.length);
        assertEquals(0xff630003, atlas[65]);
        assertEquals(0xff630f0c, atlas[64*16+10]);
        assertEquals(0xff630002, atlas[64]);
        assertEquals(0xff63000d, atlas[75]);
        assertEquals(0xff63000e, atlas[76]);
        assertEquals(0xff630001, atlas[85]);
        assertEquals(atlas[65], atlas[1]);
        assertEquals(atlas[64*16+10], atlas[20]);
        assertEquals(0, atlas[1024+24]);
        data[3*4+3] = 0;
        assertEquals(0, CapePixels.atlas(data)[65] >>> 24);
    }

    @Test void map32PixelGridToDoubleSizeAtlas() {
        byte[] data = new byte[4096];
        for (int i = 0; i < 1024; i++) {
            data[i * 4] = (byte) (i % 32);
            data[i * 4 + 1] = (byte) (i / 32);
            data[i * 4 + 3] = -1;
        }
        assertEquals(128, CapePixels.width(data));
        int[] atlas = CapePixels.atlas(data);
        assertEquals(128 * 64, atlas.length);
        int[] inside = {14, 15, 10, 9, 8, 7, 6, 5, 0, 1};
        for (int y = 0; y < 32; y++) {
            for (int b = 0; b < 20; b++) // outer face: back column b is grid column 6 + b
                assertEquals(0xff000000 | y << 8 | (6 + b), atlas[(y + 2) * 128 + 2 + b]);
            for (int i = 0; i < 20; i++) // inside: mirrored columns, pixels within each pair swapped
                assertEquals(0xff000000 | y << 8 | (2 * inside[i / 2] + 1 - i % 2), atlas[(y + 2) * 128 + 24 + i]);
        }
        assertEquals(0xff000006, atlas[2]);           // top face, first row
        assertEquals(0xff001f06, atlas[128 + 22]);     // bottom face reads the last row
        assertEquals(0, atlas[66 * 0 + 127] >>> 24);   // unused texture area stays empty
    }

    /** The inside is drawn where the game reads it, left to right as seen from in front of it; the outside stays as it was. */
    @Test void insideOfItsOwn() {
        byte[] data = new byte[6656];
        for (int i = 0; i < 1664; i++) {
            boolean in = i >= 1024;
            int j = in ? i - 1024 : i, w = in ? 20 : 32;
            data[i * 4] = (byte) (j % w);
            data[i * 4 + 1] = (byte) (j / w);
            data[i * 4 + 2] = (byte) (in ? 7 : 99);
            data[i * 4 + 3] = -1;
        }
        int[] atlas = CapePixels.atlas(data), before = CapePixels.atlas(java.util.Arrays.copyOf(data, 4096));
        assertEquals(128, CapePixels.width(data));
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 20; x++) assertEquals(0xff070000 | y << 8 | x, atlas[(y + 2) * 128 + 24 + x]);
            for (int x = 0; x < 24; x++) assertEquals(before[(y + 2) * 128 + x], atlas[(y + 2) * 128 + x]);
        }
        assertArrayEquals(java.util.Arrays.copyOf(before, 256), java.util.Arrays.copyOf(atlas, 256));
        assertFalse(CapePixels.valid(new byte[2560]));
        assertFalse(CapePixels.valid(new byte[6655]));
    }

    @Test void rejectInvalidMaps() {
        assertFalse(CapePixels.valid(new byte[4095]));
        assertFalse(CapePixels.valid(new byte[2048]));
        assertFalse(CapePixels.valid(new byte[1023]));
        assertFalse(CapePixels.valid(new byte[1025]));
        byte[] data = new byte[1024];
        data[1023] = 42;
        assertThrows(IllegalArgumentException.class, () -> CapePixels.atlas(data));
    }
}

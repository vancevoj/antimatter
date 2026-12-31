package ee.vance.antimatter.capes;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StarBookTest {
    private static final UUID ME = UUID.fromString("123e4567-e89b-42d3-a456-426614174000");

    @Test
    void asksOnceAndShowsWhatItHears() {
        StarBook b = new StarBook();
        UUID a = UUID.randomUUID(), c = UUID.randomUUID();
        long t = -5 * StarBook.SECOND;   // System.nanoTime may be anything
        assertTrue(b.star(ME, ME, t), "one's own needs nobody");
        assertFalse(b.star(a, ME, t));
        assertFalse(b.star(c, ME, t));
        var q = b.question(ME, t);
        assertEquals(ME, q.me());
        assertEquals(2, q.ask().size());
        assertNull(b.question(ME, t + 1), "one question at a time");
        b.answer(q, new int[]{q.ask().indexOf(a)}, t);
        assertTrue(b.star(a, ME, t));
        assertFalse(b.star(c, ME, t));
        t += StarBook.GAP;
        assertNull(b.question(ME, t), "everything is known");
        t += StarBook.NONE;
        assertFalse(b.star(c, ME, t));
        q = b.question(ME, t);
        assertNull(q.me(), "said already");
        assertEquals(List.of(c), q.ask());
        b.answer(q, new int[0], t);
        t += StarBook.STAR;
        assertTrue(b.star(a, ME, t), "the old answer stays until there is a new one");
        assertTrue(b.question(ME, t).ask().contains(a));
        t += StarBook.TELL;
        assertEquals(ME, b.question(ME, t).me());
    }

    @Test
    void aServiceThatIsAwayIsLeftAlone() {
        StarBook b = new StarBook();
        assertNotNull(b.question(ME, 0));
        b.failed(0);
        assertNull(b.question(ME, StarBook.AFTER_FAILURE - 1));
        assertNotNull(b.question(ME, StarBook.AFTER_FAILURE));
    }

    @Test
    void playersWithoutAnAccountAreNobody() {
        StarBook b = new StarBook();
        UUID offline = UUID.nameUUIDFromBytes("OfflinePlayer:Demo".getBytes(StandardCharsets.UTF_8));
        assertFalse(b.star(offline, ME, 0));
        assertNull(b.question(offline, 0), "nothing to say and nothing to ask");
        for (int i = 0; i < 9000; i++) b.star(UUID.randomUUID(), ME, 0);
        assertEquals(StarBook.MOST, b.question(null, 0).ask().size());
    }

    /** What leaves the computer: scrambled IDs and nothing else. */
    @Test
    void onlyScrambledIdsAreSent() throws Exception {
        UUID other = UUID.fromString("00000000-0000-4000-8000-000000000001");
        String[] sent = new String[1];
        int[] got = CapeProtocol.stars(ME, List.of(other, ME), body -> {
            sent[0] = body;
            return "{\"stars\":[1]}".getBytes(StandardCharsets.UTF_8);
        });
        assertArrayEquals(new int[]{1}, got);
        assertTrue(sent[0].matches("\\{\"me\":\"[0-9a-f]{16}\",\"ask\":\\[\"[0-9a-f]{16}\",\"[0-9a-f]{16}\"]}"), sent[0]);
        for (UUID id : List.of(ME, other)) assertFalse(sent[0].contains(id.toString().replace("-", "").substring(0, 12)));
        assertFalse(CapeProtocol.designKey(ME).startsWith(CapeProtocol.starKey(ME)), "not the key of the cape");
        assertThrows(IOException.class, () -> CapeProtocol.stars(null, List.of(), body -> "{}".getBytes(StandardCharsets.UTF_8)));
    }
}

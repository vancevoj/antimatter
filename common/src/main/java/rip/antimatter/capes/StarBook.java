package rip.antimatter.capes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Who has a star, as far as is known, and when to ask again. Knows no game and no network, so that a test can play it. Game thread only. */
final class StarBook {
    /** Players in one question, the time between two, and how long an answer counts. */
    static final int MOST = 200;
    static final long SECOND = 1_000_000_000L, GAP = 10 * SECOND, STAR = 1800 * SECOND, NONE = 300 * SECOND, AFTER_FAILURE = 300 * SECOND, TELL = 6 * 3600 * SECOND;
    private static final int KEPT = 4096;

    private static final class Entry {
        boolean star, wanted = true;
        long until;
    }

    /** @param me tell the others about this player, or null; {@code ask} may be empty then */
    static final class Question {
        private final UUID me;
        private final List<UUID> ask;

        public Question(UUID me, List<UUID> ask) {
            this.me = me;
            this.ask = ask;
        }

        public UUID me() { return me; }
        public List<UUID> ask() { return ask; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Question)) return false;
            Question that = (Question) value;
            return java.util.Objects.equals(this.me, that.me)
                    && java.util.Objects.equals(this.ask, that.ask);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.me, this.ask);
        }

    }

    private final Map<UUID, Entry> known = new HashMap<>();
    private long next, tellAt;
    private boolean asked, told;

    /** Somebody is shown in the player list. Players of servers without accounts have no ID that means anything. */
    boolean star(UUID id, UUID me, long now) {
        if (id.equals(me)) return true;
        if (id.version() != 4) return false;
        Entry e = known.get(id);
        if (e == null) {
            if (known.size() >= KEPT) known.clear();
            known.put(id, new Entry());
            return false;
        }
        if (!e.wanted && now - e.until >= 0) e.wanted = true;   // the old answer is shown until there is a new one
        return e.star;
    }

    /** What to ask now, or null. Only while on a server. */
    Question question(UUID me, long now) {
        if (asked && now - next < 0) return null;
        boolean tell = me != null && me.version() == 4 && (!told || now - tellAt >= 0);
        List<UUID> ask = new ArrayList<>();
        for (Map.Entry<UUID, Entry> e : known.entrySet()) {
            if (!e.getValue().wanted) continue;
            ask.add(e.getKey());
            if (ask.size() == MOST) break;
        }
        if (!tell && ask.isEmpty()) return null;
        asked = true;
        next = now + GAP;
        return new Question(tell ? me : null, ask);
    }

    /** @param stars places in {@link Question#ask} */
    void answer(Question q, int[] stars, long now) {
        if (q.me != null) {
            told = true;
            tellAt = now + TELL;
        }
        for (int i = 0; i < q.ask.size(); i++) {
            Entry e = known.get(q.ask.get(i));
            if (e == null) continue;
            e.star = false;
            for (int s : stars) e.star |= s == i;
            e.wanted = false;
            e.until = now + (e.star ? STAR : NONE);
        }
    }

    void failed(long now) {
        next = now + AFTER_FAILURE;
    }

    void forget() {
        known.clear();
        told = asked = false;
    }
}

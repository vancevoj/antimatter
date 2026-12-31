package ee.vance.antimatter.oled;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Section change numbers taken without a fresh number per change answer every question the readers ask exactly as fresh
 * numbers do: is this mesh older than the last change (published <= dirty), did the section change since a reader wrote
 * its number down, did anything change at all.
 */
class OledDirtTest {
    @Test
    void sameAnswersAsAFreshNumberPerChange() {
        Random r = new Random(9);
        int n = 40;
        // the old scheme: its own sequence, a fresh number per change and per task
        long oldSeq = 0;
        long[] oldDirty = new long[n];
        long[] oldPub = new long[n];
        long[] oldRecorded = new long[n];
        // the new scheme on the real classes
        long[] dirty = new long[n];
        long[] pub = new long[n];
        long[] recorded = new long[n];
        boolean[] isRecorded = new boolean[n];
        // tasks in flight: section, old number, new number
        java.util.ArrayList<long[]> tasks = new java.util.ArrayList<>();
        long oldChanges = oldSeq;
        long newChanges = OledSection.SEQ.get() + OledDirt.events;
        int questions = 0;
        for (int step = 0; step < 200_000; step++) {
            int s = r.nextInt(n);
            switch (r.nextInt(6)) {
                case 0, 1 -> { // a block change
                    oldDirty[s] = ++oldSeq;
                    dirty[s] = OledDirt.changed();
                }
                case 2 -> { // a rebuild task is made (it snapshots the section now)
                    tasks.add(new long[]{s, ++oldSeq, OledSection.SEQ.incrementAndGet()});
                }
                case 3 -> { // a task publishes its mesh
                    if (!tasks.isEmpty()) {
                        long[] t = tasks.remove(r.nextInt(tasks.size()));
                        int ts = (int) t[0];
                        oldPub[ts] = Math.max(oldPub[ts], t[1]);
                        pub[ts] = Math.max(pub[ts], t[2]);
                    }
                }
                case 4 -> { // a reader writes the section's number down
                    oldRecorded[s] = oldDirty[s];
                    recorded[s] = dirty[s];
                    isRecorded[s] = true;
                    OledDirt.recorded();
                }
                default -> { // the readers' questions
                    for (int i = 0; i < n; i++) {
                        assertEquals(oldPub[i] <= oldDirty[i], pub[i] <= dirty[i], "stale mesh, step " + step);
                        if (isRecorded[i]) {
                            assertEquals(oldDirty[i] != oldRecorded[i], dirty[i] != recorded[i], "changed since written down, step " + step);
                        }
                        questions++;
                    }
                    long oc = oldSeq;
                    long nc = OledSection.SEQ.get() + OledDirt.events;
                    assertEquals(oc != oldChanges, nc != newChanges, "anything changed, step " + step);
                    oldChanges = oc;
                    newChanges = nc;
                }
            }
        }
        assertTrue(questions > 100_000);
    }
}

package ee.vance.antimatter.oled;

/**
 * A section's change number without a locked instruction per change.
 *
 * <p>Every {@code setDirty} used to take a fresh number from the shared sequence (an atomic increment and a volatile
 * store, two locked instructions, each waiting for the section's cache line: 648 calls when a chunk arrives). The number
 * only has to sort right against the rebuild tasks' numbers and differ from any number a reader wrote down before the
 * change. So a change now takes the sequence's current value: it is at least the number of every task made before it
 * (a mesh from such a task is older than the change, {@code published <= dirty}) and below every task made after it.
 * When a reader has written numbers down since the sequence last moved ({@link #recorded}), the next change moves the
 * sequence once first, so it differs from all of them. {@link #events} counts changes for readers that only ask whether
 * anything changed.
 */
public final class OledDirt {
    /** The sequence value when a reader last wrote a section's change number down. */
    private static volatile long mark = -1;
    /** Section changes (setDirty), for change detection only: any change moves it. */
    public static long events;

    private OledDirt() {
    }

    /** setDirty: the section's new change number. */
    public static long changed() {
        events++;
        long s = OledSection.SEQ.get();
        if (s <= mark) {
            s = OledSection.SEQ.incrementAndGet();
        }
        return s;
    }

    /** A reader wrote a section's change number down: the next change must get a number it has not seen. */
    public static void recorded() {
        long s = OledSection.SEQ.get();
        if (mark != s) {
            mark = s;
        }
    }
}

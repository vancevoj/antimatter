package ee.vance.antimatter.platform;

/**
 * Patches of other mods in the game's classes only run on the threads they were written for. Next to other mods each of
 * them begins with this question ({@code platform/Others}); on a core of the crowd the answer is an exception that sends
 * the piece of work back to the game thread. Small on purpose: called from classes that load very early.
 */
public final class Door {
    /** A thread that does work of the game thread. */
    public abstract static class Elsewhere extends Thread {
        protected Elsewhere(String name) {
            super(name);
        }
    }

    private Door() {
    }
}

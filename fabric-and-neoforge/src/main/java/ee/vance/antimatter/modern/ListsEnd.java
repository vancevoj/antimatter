package ee.vance.antimatter.modern;

import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;

/**
 * Other mods (Litematica, Physics Mod) do their part at the end of the game's own making of the draw lists. A method we
 * leave at its first line never comes to its end, so next to them it runs through with nothing to do, and our lists are
 * put in as its result before the other mods see it. {@code platform/Beside} says whether such a mod is there.
 */
public final class ListsEnd {
    /** Set before any game class loads. */
    public static volatile boolean needed;
    /** Our lists for the call that runs now (drawing thread only). */
    public static ChunkSectionsToRender made;

    private ListsEnd() {
    }
}

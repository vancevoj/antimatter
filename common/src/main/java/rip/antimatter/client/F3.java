package rip.antimatter.client;

import rip.antimatter.modern.SectionDraws;
import rip.antimatter.modern.Unseen;
import rip.antimatter.plain.Plain;
import java.util.ArrayList;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.resources.Identifier;

/** Add one group below the game's frame information. */
public final class F3 {
    private static final Identifier GROUP = Identifier.fromNamespaceAndPath("antimatter", "performance");

    private F3() {
    }

    public static void show(DebugScreenDisplayer out) {
        var lines = new ArrayList<String>();
        lines.add(F3Facts.title(Plain.version()));
        for (F3Facts.Fact f : F3Facts.all(SectionDraws::f3, Unseen::f3)) lines.add(f.name() + ": " + f.value());
        out.addToGroup(GROUP, lines);
    }
}

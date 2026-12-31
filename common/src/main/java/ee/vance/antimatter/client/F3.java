package ee.vance.antimatter.client;

import ee.vance.antimatter.modern.SectionDraws;
import ee.vance.antimatter.modern.Unseen;
import ee.vance.antimatter.plain.Plain;
import net.minecraft.client.gui.components.debug.DebugColumn;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;

/** Antimatter's section of the debug screen: one group like those of the game, which also draws it. Render thread. */
public final class F3 {
    private static DebugGroup group;

    private F3() {
    }

    public static void show(DebugScreenDisplayer out) {
        if (group == null) group = DebugGroup.Builder.titled(F3Facts.title(Plain.version())).withAccentColor(0xFFFFFF).withPreferredColumn(DebugColumn.Side.RIGHT).build();
        for (F3Facts.Fact f : F3Facts.all(SectionDraws::f3, Unseen::f3)) out.addFactToGroup(group, f.name(), v -> v.value(f.value()));
    }
}

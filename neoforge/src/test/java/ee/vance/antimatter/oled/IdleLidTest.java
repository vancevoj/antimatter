package ee.vance.antimatter.oled;

import net.minecraft.world.level.block.entity.ChestLidController;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The idle rule for chest lids: once the lid rests (openness equal to last tick's and at its target), vanilla's own
 * client tick changes nothing, so not running it leaves the same state for whatever reads it next.
 */
class IdleLidTest {
    @Test
    void aRestingLidTickIsANoOp() throws Exception {
        Field open = ChestLidController.class.getDeclaredField("shouldBeOpen");
        Field o = ChestLidController.class.getDeclaredField("openness");
        Field oo = ChestLidController.class.getDeclaredField("oOpenness");
        open.setAccessible(true);
        o.setAccessible(true);
        oo.setAccessible(true);
        for (boolean target : new boolean[]{true, false, true}) {
            ChestLidController lid = new ChestLidController();
            lid.shouldBeOpen(target);
            int ticks = 0;
            // tick until the rule says "at rest"
            while (!(o.getFloat(lid) == oo.getFloat(lid) && o.getFloat(lid) == (open.getBoolean(lid) ? 1.0F : 0.0F))) {
                lid.tickLid();
                ticks++;
            }
            float a = o.getFloat(lid);
            float b = oo.getFloat(lid);
            for (int i = 0; i < 100; i++) {
                lid.tickLid();
                assertEquals(Float.floatToIntBits(a), Float.floatToIntBits(o.getFloat(lid)));
                assertEquals(Float.floatToIntBits(b), Float.floatToIntBits(oo.getFloat(lid)));
                assertEquals(Float.floatToIntBits(lid.getOpenness(0.37F)), Float.floatToIntBits(a));
            }
            System.out.println("IdleLidTest: target " + target + " rests after " + ticks + " ticks, 100 more ticks changed nothing");
        }
    }
}

package ee.vance.antimatter.oled;

import net.minecraft.world.entity.AnimationState;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The catch-up proof for culled entities: vanilla's keyframe animation clock ({@code AnimationState}) only advances
 * when the model is posed, so an entity that was not drawn for a while (out of view, or culled by occlusion) is posed
 * on its next frame with one large step instead of many small ones. With the speed every vanilla model uses (1.0),
 * the result is the same either way: the clock is a sum of whole-millisecond differences, exact in a float below
 * 2^24 ms (4.6 hours) per step. Random frame times, random hidden spans, starts and stops between them.
 */
class AnimationCatchUpTest {
    @Test
    void oneLargeStepEqualsManySmallOnes() {
        Random r = new Random(1216);
        for (int run = 0; run < 2000; run++) {
            AnimationState drawn = new AnimationState();
            AnimationState hidden = new AnimationState();
            int tick = r.nextInt(5_000_000);
            drawn.start(tick);
            hidden.start(tick);
            float partial = 0;
            int frames = 50 + r.nextInt(2000);
            boolean seen = true;
            for (int f = 0; f < frames; f++) {
                partial += 0.02f + r.nextFloat() * 0.6f;
                while (partial >= 1) {
                    partial -= 1;
                    tick++;
                }
                if (r.nextInt(300) == 0) {
                    seen = !seen; // the entity goes out of view or comes back
                }
                float age = tick + partial;
                drawn.updateTime(age, 1.0f); // vanilla: drawn every frame
                if (seen) {
                    hidden.updateTime(age, 1.0f); // culled while out of view
                }
            }
            float age = tick + partial;
            hidden.updateTime(age, 1.0f); // the first frame back in view
            drawn.updateTime(age, 1.0f);
            assertEquals(drawn.getAccumulatedTime(), hidden.getAccumulatedTime(), "run " + run);
        }
    }
}

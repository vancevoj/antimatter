package ee.vance.antimatter.mixin.wgfeat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.NetherFortressStructure;
import org.spongepowered.asm.mixin.Mixin;

/**
 * The game plans structures on all workers, but this one counts its rooms in static fields. Two planned at the same time
 * count together and come out different from what the seed says (Mojang's own fault, seen in the real game). One at a time.
 */
@Mixin(NetherFortressStructure.class)
public abstract class FortressPlanMixin {
    @WrapMethod(method = "generatePieces")
    private static void antimatter$alone(StructurePiecesBuilder builder, Structure.GenerationContext context, Operation<Void> game) {
        synchronized (NetherFortressStructure.class) {
            game.call(builder, context);
        }
    }
}

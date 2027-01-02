package rip.antimatter.neo;

import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.block.dispatch.WeightedVariants;
import net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.client.model.quad.BakedNormals;

/**
 * Which blocks look the way the game itself draws them, so that a section builder of ours may do it. NeoForge lets
 * models ask for data of their place, colour and light their corners, and blocks answer for their neighbors: all of
 * that is NeoForge's to draw. The answers are not cheap, whoever asks keeps them.
 */
public final class Models {
    private Models() {
    }

    /** The model gives the same faces wherever the block stands, in the game's own form. */
    public static boolean plain(BlockStateModel m) {
        return shade(m) != null;
    }

    /** Whether its faces are shaded in the corners (all parts alike), or null: not plain. */
    private static Boolean shade(BlockStateModel m) {
        if (m.getClass() == SingleVariant.class) return shade(((SingleVariant) m).model);
        Boolean all = null;
        if (m.getClass() == WeightedVariants.class) {
            for (var w : ((WeightedVariants) m).list.unwrap()) {
                Boolean one = shade(w.value());
                if (one == null || all != null && !all.equals(one)) return null;
                all = one;
            }
            return all;
        }
        if (m.getClass() != MultiPartModel.class) return null;
        MultiPartModel p = (MultiPartModel) m;
        for (BlockStateModel child : p.shared.selectModels(p.blockState)) {
            Boolean one = shade(child);
            if (one == null || all != null && !all.equals(one)) return null;
            all = one;
        }
        return all == null ? Boolean.TRUE : all; // a fence post without a post: no faces at all
    }

    private static Boolean shade(BlockStateModelPart part) {
        if (part.getClass() != SimpleModelWrapper.class) return null;
        for (Direction d : Direction.values()) for (BakedQuad q : part.getQuads(d)) if (!plain(q)) return null;
        for (BakedQuad q : part.getQuads(null)) if (!plain(q)) return null;
        return part.useAmbientOcclusion();
    }

    /** NeoForge writes the way a quad faces and a white colour into every quad it bakes: only another normal than its own makes a difference to the light (colours go into the mesh as they are). */
    private static boolean plain(BakedQuad q) {
        if (!q.materialInfo().ambientOcclusion()) return false;
        BakedNormals n = q.bakedNormals();
        if (n == BakedNormals.UNSPECIFIED) return true;
        int own = BakedNormals.computeQuadNormal(q.position0(), q.position1(), q.position2(), q.position3());
        for (int i = 0; i < 4; i++) if (n.normal(i) != own && !BakedNormals.isUnspecified(n.normal(i))) return false;
        return true;
    }
}

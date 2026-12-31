package ee.vance.antimatter.modern;

import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;

/**
 * What Antimatter Shaders wants to know about things while they are written down: which entity, block entity or item a
 * vertex belongs to (in the free bits of its overlay coordinate) and which of its programs draws it. Null while no
 * pack is on, and then nothing here costs more than looking that up.
 */
public final class Tagging {
    /** Any thread may ask, each about the thing it is noting down itself. */
    public interface Tagger {
        /** The overlay coordinate with the tag of what this thread notes down now; one that has a tag stays as it is. */
        int overlay(int overlay);

        /** 0 for everything the game would draw together; other kinds never share a draw with it. */
        int kind(int overlay);

        /** The same for geometry that writes its vertices later. */
        SubmitNodeCollector.CustomGeometryRenderer geometry(SubmitNodeCollector.CustomGeometryRenderer geometry);

        void moving(MovingBlockRenderState block);

        /** From here to {@link #exit} this thread notes down this entity (or block entity). Whoever does not go through the game's dispatcher says so itself. */
        default void enter(EntityRenderState entity) {
        }

        default void enter(BlockEntityRenderState block) {
        }

        default void exit() {
        }

        /** The same material for things of this kind: it equals no other kind's, and {@link #drawing} is the kind while it draws. */
        default PreparedRenderType marked(PreparedRenderType material, int kind) {
            return material;
        }
    }

    public static final int KINDS = 3;
    public static volatile Tagger tagger;
    /** The kind of what is put into the vertex buffers now, and of what is drawn now. Render thread. */
    public static int building, drawing;

    private Tagging() {
    }
}

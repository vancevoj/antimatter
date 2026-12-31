package ee.vance.antimatter.mesher;

import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;

/** What the mesher knows about one block state, worked out once for each set of models (see {@link Table}). Nothing here depends on a place in the world. */
public final class Info {
    /** How the parts of the model are found: one part, one of several by chance, several (each fixed or by chance), by asking the model. */
    static final int NONE = 0, ONE = 1, PICK = 2, MANY = 3, ASK = 4;
    /** Answers that a block may give differently at each place. */
    static final int NO = 0, YES = 1, PLACE = 2;

    final Table table;
    final BlockState state;
    /** The number of this state and its bits, as they stand in a cell (see {@link Build}). */
    int cell;

    boolean blockEntity, model, fluid, glows, emissive, offset;
    int emission;
    /** The game's number of the state, and of the block its fluid is alone. For shader packs. */
    int number, fluidNumber;
    /** The whole block collides as a full cube. */
    int full;
    /** How dark the block makes the corners next to it, when that is not one of the two usual values. */
    float shade;
    boolean shadeAtPlace;
    /** Per direction: this side is a full square for its neighbor, or nothing at all. */
    int fullSides, openSides;
    /** The block has a rule of its own about neighbors that hide it (glass next to glass). */
    boolean skips;

    int how;
    Part one;
    Part[] pick;
    Part[][] many;
    BlockStateModel game;
    /** The game builds this block itself: a model from somewhere else, or quads that do not fit. */
    boolean foreign;
    /** The loader or a mod has its own way with this block: the game builds every section it stands in. */
    boolean left;
    /** Answers about its light and the faces of its neighbors depend on the place: it is asked each time. */
    boolean asks;
    /** Some of its faces are no whole side of a block. */
    boolean slanted;
    /** A leaf that hides the sides it shares with other leaves (terrain.leafCull): its sides with filled gaps, by variant. Null: not such a leaf. */
    Part[] leaf;
    /** Leaves in the opaque layer. */
    boolean solidLayer;
    Tints.Source[] tints;

    FluidState fluidState;
    Fluid liquid;
    float fluidHeight;
    boolean solidMaterial;
    /** Water shows its overlay texture against this block. */
    boolean overlay;
    /** A fluid and nothing else. */
    boolean bare;
    /** Looked up when a block of it is first built. */
    Table.FluidLook look;

    Info(Table table, BlockState state) {
        this.table = table;
        this.state = state;
    }
}

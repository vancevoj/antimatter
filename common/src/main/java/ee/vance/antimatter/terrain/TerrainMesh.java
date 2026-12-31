package ee.vance.antimatter.terrain;

/** Duck interface on MeshData: what the worker thread already did to the mesh. */
public interface TerrainMesh {
    MeshPrep.Info antimatter$info();

    void antimatter$info(MeshPrep.Info info);

    /** The mesher's block of every quad (pos and material words, {@link ExtVertex}), only for the extended format. */
    int[] antimatter$ext();

    void antimatter$ext(int[] quadInfo);

    /** The pack's data it was recorded with ({@code ShaderBridge.TerrainVertex}); null: none, or not all that data asks for. */
    Object antimatter$extFor();

    void antimatter$extFor(Object terrainVertex);

    /** Every quad is a layer-move copy (no area with vanilla's shaders): the section resorts it only while the pack draws. */
    boolean antimatter$copiesOnly();

    void antimatter$copiesOnly(boolean only);
}

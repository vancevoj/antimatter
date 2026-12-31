package ee.vance.antimatter.terrain;

/** Duck interface on MeshData: the eviction generation of the build that made it, -1 = unknown (always accepted). */
public interface OledMesh {
    int antimatter$oledGen();

    void antimatter$oledGen(int gen);
}

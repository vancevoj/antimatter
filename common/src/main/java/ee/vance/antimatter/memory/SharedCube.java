package ee.vance.antimatter.memory;

import net.minecraft.client.model.geom.ModelPart;

/** A finished cube of an entity model and the texture size it was made for. */
public record SharedCube(int u, int v, ModelPart.Cube cube) {
}

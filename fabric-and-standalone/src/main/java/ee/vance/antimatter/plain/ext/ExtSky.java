package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtSky {
    default boolean renderClouds(net.minecraft.client.multiplayer.ClientLevel level, int ticks, float partialTick, com.mojang.blaze3d.vertex.PoseStack pose, double x, double y, double z, org.joml.Matrix4f view, org.joml.Matrix4f projection) { return false; }
}

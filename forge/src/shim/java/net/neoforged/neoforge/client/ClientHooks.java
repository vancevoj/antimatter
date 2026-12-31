package net.neoforged.neoforge.client;

import net.minecraftforge.client.ForgeHooksClient;

/** NeoForge's hooks of this name, answered by Forge's. */
public final class ClientHooks {
    public static boolean isNameplateInRenderDistance(net.minecraft.world.entity.Entity e, double distSqr) { return ForgeHooksClient.isNameplateInRenderDistance(e, distSqr); }
    public static void addAdditionalGeometry(java.util.List<?> none, java.util.function.Function<net.minecraft.client.renderer.RenderType, com.mojang.blaze3d.vertex.VertexConsumer> f, Object region, Object pose) { }
    public static void drawScreen(net.minecraft.client.gui.screens.Screen s, net.minecraft.client.gui.GuiGraphics g, int x, int y, float t) { ForgeHooksClient.drawScreen(s, g, x, y, t); }
    private ClientHooks() { }
}

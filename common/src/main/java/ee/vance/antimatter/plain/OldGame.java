package ee.vance.antimatter.plain;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Small things this version of Minecraft does not have as a piece of its own yet. */
public final class OldGame {
    private OldGame() {
    }

    /** The same values, in the same order, as the game's own draw of a vertex buffer. */
    public static void uniforms(ShaderInstance s, VertexFormat.Mode mode, Matrix4f view, Matrix4f projection, Window window) {
        for (int i = 0; i < 12; i++) s.setSampler(SAMPLERS[i], RenderSystem.getShaderTexture(i));
        if (s.MODEL_VIEW_MATRIX != null) s.MODEL_VIEW_MATRIX.set(view);
        if (s.PROJECTION_MATRIX != null) s.PROJECTION_MATRIX.set(projection);
        if (s.INVERSE_VIEW_ROTATION_MATRIX != null) s.INVERSE_VIEW_ROTATION_MATRIX.set(RenderSystem.getInverseViewRotationMatrix());
        if (s.COLOR_MODULATOR != null) s.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        if (s.GLINT_ALPHA != null) s.GLINT_ALPHA.set(RenderSystem.getShaderGlintAlpha());
        if (s.FOG_START != null) s.FOG_START.set(RenderSystem.getShaderFogStart());
        if (s.FOG_END != null) s.FOG_END.set(RenderSystem.getShaderFogEnd());
        if (s.FOG_COLOR != null) s.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        if (s.FOG_SHAPE != null) s.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        if (s.TEXTURE_MATRIX != null) s.TEXTURE_MATRIX.set(RenderSystem.getTextureMatrix());
        if (s.GAME_TIME != null) s.GAME_TIME.set(RenderSystem.getShaderGameTime());
        if (s.SCREEN_SIZE != null) s.SCREEN_SIZE.set((float) window.getWidth(), (float) window.getHeight());
        if (s.LINE_WIDTH != null && (mode == VertexFormat.Mode.LINES || mode == VertexFormat.Mode.LINE_STRIP)) s.LINE_WIDTH.set(RenderSystem.getShaderLineWidth());
        RenderSystem.setupShaderLights(s);
    }

    private static final String[] SAMPLERS = java.util.stream.IntStream.range(0, 12).mapToObj(i -> "Sampler" + i).toArray(String[]::new);

    /** Far to near as seen from the camera, in the game's own arithmetic (it rounds the camera to float first). */
    public static VertexSorting sortingFrom(Vec3 camera, BlockPos origin) {
        return VertexSorting.byDistance((float) camera.x - origin.getX(), (float) camera.y - origin.getY(), (float) camera.z - origin.getZ());
    }

    private static net.minecraft.client.renderer.RenderType clouds, cloudsDepth;

    /** The state 1.20.1 sets by hand around its cloud passes. */
    public static net.minecraft.client.renderer.RenderType clouds(boolean depthOnly) {
        var known = depthOnly ? cloudsDepth : clouds;
        if (known != null) return known;
        var made = new net.minecraft.client.renderer.RenderType("antimatter_clouds", com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL, VertexFormat.Mode.QUADS, 256, false, false, () -> {
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.blendFuncSeparate(770, 771, 1, 771);
            RenderSystem.depthMask(true);
            RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionTexColorNormalShader);
            RenderSystem.setShaderTexture(0, new net.minecraft.resources.ResourceLocation("textures/environment/clouds.png"));
            RenderSystem.colorMask(!depthOnly, !depthOnly, !depthOnly, !depthOnly);
        }, () -> {
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.defaultBlendFunc();
        }) { };
        if (depthOnly) cloudsDepth = made; else clouds = made;
        return made;
    }
}

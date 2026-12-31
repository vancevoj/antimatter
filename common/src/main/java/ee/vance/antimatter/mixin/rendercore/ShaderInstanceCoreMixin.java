package ee.vance.antimatter.mixin.rendercore;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.shaders.ProgramManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.rendercore.CoreShader;
import ee.vance.antimatter.rendercore.CoreUniform;
import ee.vance.antimatter.rendercore.FastShader;
import ee.vance.antimatter.rendercore.Submit;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

/**
 * Vanilla's shader protocol at the cost of what changed (see {@link FastShader}): the same samplers, textures, program
 * and uniform values reach GL before every draw, without the per-draw string building, name lookups and repeated
 * uploads. The bodies below are vanilla 1.21.1's, line for line, except where the comments say.
 */
@Mixin(ShaderInstance.class)
public abstract class ShaderInstanceCoreMixin implements CoreShader {
    @Shadow @Final private Map<String, Object> samplerMap;
    @Shadow @Final private List<String> samplerNames;
    @Shadow @Final private List<Integer> samplerLocations;
    @Shadow @Final private List<Uniform> uniforms;
    @Shadow @Final private List<Integer> uniformLocations;
    @Shadow @Final private int programId;
    @Shadow private boolean dirty;
    @Shadow @Final private com.mojang.blaze3d.shaders.BlendMode blend;
    @Shadow private static ShaderInstance lastAppliedShader;
    @Shadow private static int lastProgramId;

    @Shadow
    public abstract void setSampler(String name, Object value);

    /** Sampler units already set in this program (a unit is the sampler's index: a constant per program). */
    @Unique private boolean[] antimatter$unitSet;
    /** {@link FastShader#programEpoch} the units were set in: a later epoch sets them again (the program may be relinked). */
    @Unique private int antimatter$unitEpoch = -1;
    /** The last apply came from outside the core's own draw: other code held the program until this apply. */
    @Unique private boolean antimatter$external;
    @Unique private boolean antimatter$vetted;

    @Inject(method = "setDefaultUniforms", at = @At("HEAD"), cancellable = true)
    private void antimatter$defaults(VertexFormat.Mode mode, Matrix4f modelView, Matrix4f projection, Window window, CallbackInfo ci) {
        if (!FastShader.defaults()) {
            return;
        }
        ShaderInstance self = (ShaderInstance) (Object) this;
        for (int i = 0; i < 12; i++) {
            int j = RenderSystem.getShaderTexture(i);
            // vanilla: this.setSampler("Sampler" + i, j), a new string and a boxed id each time; here an equal constant
            // name, and the map entry is left alone when it already holds this id (same contents, same dirty flag)
            String name = FastShader.SAMPLER_NAMES[i];
            if (this.samplerMap.get(name) instanceof Integer prev && prev == j) {
                this.dirty = true;
            } else {
                this.setSampler(name, j);
            }
        }
        if (self.MODEL_VIEW_MATRIX != null) {
            self.MODEL_VIEW_MATRIX.set(modelView);
        }
        if (self.PROJECTION_MATRIX != null) {
            self.PROJECTION_MATRIX.set(projection);
        }
        if (self.INVERSE_VIEW_ROTATION_MATRIX != null) {
            self.INVERSE_VIEW_ROTATION_MATRIX.set(RenderSystem.getInverseViewRotationMatrix());
        }
        if (self.COLOR_MODULATOR != null) {
            self.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        }
        if (self.GLINT_ALPHA != null) {
            self.GLINT_ALPHA.set(RenderSystem.getShaderGlintAlpha());
        }
        if (self.FOG_START != null) {
            self.FOG_START.set(RenderSystem.getShaderFogStart());
        }
        if (self.FOG_END != null) {
            self.FOG_END.set(RenderSystem.getShaderFogEnd());
        }
        if (self.FOG_COLOR != null) {
            self.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        }
        if (self.FOG_SHAPE != null) {
            self.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        }
        if (self.TEXTURE_MATRIX != null) {
            self.TEXTURE_MATRIX.set(RenderSystem.getTextureMatrix());
        }
        if (self.GAME_TIME != null) {
            self.GAME_TIME.set(RenderSystem.getShaderGameTime());
        }
        if (self.SCREEN_SIZE != null) {
            self.SCREEN_SIZE.set((float) window.getWidth(), (float) window.getHeight());
        }
        if (self.LINE_WIDTH != null && (mode == VertexFormat.Mode.LINES || mode == VertexFormat.Mode.LINE_STRIP)) {
            self.LINE_WIDTH.set(RenderSystem.getShaderLineWidth());
        }
        RenderSystem.setupShaderLights(self);
        ci.cancel();
    }

    /**
     * Vanilla binds program 0 and unbinds every sampler texture after each draw, and the next draw binds them all again.
     * Here the program and the textures stay bound in GL, and the bookkeeping is vanilla's: no program is believed bound
     * (the next apply binds its program again) and GlStateManager's texture cache forgets what each sampler unit holds
     * (vanilla's own "unknown", as after a texture delete), so the next bind on that unit reaches GL. Code that binds
     * programs or textures with raw GL between draws (other mods on screens and in the world) is never trusted: the
     * cache never claims a binding GL may no longer have. A bound texture no program samples changes no pixel.
     */
    @Inject(method = "clear", at = @At("HEAD"), cancellable = true)
    private void antimatter$clear(CallbackInfo ci) {
        if (!FastShader.clear()) {
            return;
        }
        RenderSystem.assertOnRenderThread();
        lastProgramId = -1;
        lastAppliedShader = null;
        // a render target's color texture (and the main target's, which the window blit samples by id) is unbound as
        // vanilla does: it is drawn into next, and a texture bound while its framebuffer is drawn into is a feedback
        // loop on strict drivers even when unsampled
        int n = this.samplerLocations.size();
        int active = -1;
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        RenderTarget mt = mc == null ? null : mc.getMainRenderTarget();
        int mainColor = -2;
        if (mt != null) {
            // An id comparison, not a read of the image: direct present must not count it as one (it would copy the
            // window into the main target on every direct frame, and from the window blit's own replay at the end)
            boolean quiet = ee.vance.antimatter.present.DirectPresent.quiet;
            ee.vance.antimatter.present.DirectPresent.quiet = true;
            try {
                mainColor = mt.getColorTextureId();
            } finally {
                ee.vance.antimatter.present.DirectPresent.quiet = quiet;
            }
        }
        for (int j = 0; j < n; j++) {
            Object o = this.samplerMap.get(this.samplerNames.get(j));
            if (o == null) {
                continue;
            }
            if (o instanceof RenderTarget || o instanceof Integer id && id == mainColor || !FastShader.forgetUnit(j)) {
                if (active == -1) {
                    active = GlStateManager._getActiveTexture();
                }
                GlStateManager._activeTexture(33984 + j);
                GlStateManager._bindTexture(0);
            }
        }
        if (active != -1) {
            GlStateManager._activeTexture(active);
        }
        ci.cancel();
    }

    @Inject(method = "apply", at = @At("HEAD"), cancellable = true)
    private void antimatter$apply(CallbackInfo ci) {
        if (!FastShader.apply()) {
            return;
        }
        RenderSystem.assertOnRenderThread();
        if (!antimatter$vetted) {
            // uniforms may skip unchanged uploads only when every one has its own location (vanilla uploads a uniform
            // the program lacks to location 0, so order between those uploads would matter)
            antimatter$vetted = true;
            boolean allLocated = uniformLocations.size() == uniforms.size();
            for (Uniform u : uniforms) {
                ((CoreUniform) u).antimatter$allowSkip(allLocated);
            }
        }
        this.dirty = false;
        lastAppliedShader = (ShaderInstance) (Object) this;
        this.blend.apply();
        if (this.programId != lastProgramId) {
            ProgramManager.glUseProgram(this.programId);
            lastProgramId = this.programId;
        }
        int active = GlStateManager._getActiveTexture();
        int n = this.samplerLocations.size();
        boolean[] set = antimatter$unitSet;
        // An apply from outside the core's draw and vanilla's VertexBuffer draw (another mod driving a vanilla shader
        // itself) hands the program to code that may change its uniforms with raw GL before it draws: that apply and
        // the next one send everything, as vanilla does every time.
        boolean external = !Submit.drawing() && !FastShader.inVboDraw;
        boolean resend = external || antimatter$external;
        antimatter$external = external;
        if (set == null || set.length != n) {
            set = antimatter$unitSet = new boolean[n];
        } else if (resend || antimatter$unitEpoch != FastShader.programEpoch) {
            java.util.Arrays.fill(set, false);
        }
        antimatter$unitEpoch = FastShader.programEpoch;
        if (resend) {
            for (Uniform u : this.uniforms) {
                ((CoreUniform) u).antimatter$forget();
            }
        }
        for (int j = 0; j < n; j++) {
            String s = this.samplerNames.get(j);
            Object object = this.samplerMap.get(s);
            if (object != null) {
                if (!set[j]) {
                    // vanilla looks the location up by name and sets the unit on every apply; the unit is j, always
                    Uniform.uploadInteger(Uniform.glGetUniformLocation(this.programId, s), j);
                    set[j] = true;
                } else {
                    FastShader.countSamplerLookup();
                }
                RenderSystem.activeTexture(33984 + j);
                int l = -1;
                if (object instanceof RenderTarget rt) {
                    l = rt.getColorTextureId();
                } else if (object instanceof AbstractTexture t) {
                    l = t.getId();
                } else if (object instanceof Integer id) {
                    l = id;
                }
                if (l != -1) {
                    RenderSystem.bindTexture(l);
                }
            }
        }
        GlStateManager._activeTexture(active);
        for (Uniform uniform : this.uniforms) {
            uniform.upload();
        }
        ci.cancel();
    }

    @Unique private int antimatter$vertexId = -1;

    @Override
    public boolean antimatter$vertexIdFree() {
        if (antimatter$vertexId < 0) {
            boolean uses = true;
            try {
                int id = ((ProgramCoreAccessor) ((ShaderInstance) (Object) this).getVertexProgram()).antimatter$id();
                String src = org.lwjgl.opengl.GL20C.glGetShaderSource(id);
                uses = src == null || src.isEmpty() || src.contains("gl_VertexID");
            } catch (Throwable t) {
                uses = true;
            }
            antimatter$vertexId = uses ? 1 : 0;
        }
        return antimatter$vertexId == 0;
    }
}

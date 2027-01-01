package ee.vance.antimatter.gui;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.gui.BufferSourceAccessor;
import ee.vance.antimatter.mixin.gui.LightTextureAccessor;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * G1: the GUI item icon atlas (a 1.21.1 backport of the idea Mojang shipped in 1.21.6, built on runtime proof).
 *
 * <p>Per item draw in {@code GuiGraphics.renderItem}: resolve the model like vanilla (overrides included, so compass,
 * clock, bow pull and friends key on the model they resolve to), build a key from everything that changes the picture,
 * and either queue one textured quad from the atlas or let vanilla draw. A new key is captured into an atlas cell with
 * the exact vanilla render path (same pose, projection, lighting, render types and buffer order, only the viewport is
 * shifted onto the cell), read back asynchronously, and used only after the pixel proof passes: every pixel is fully
 * opaque or fully transparent (so compositing over any background is exact), nothing touches the guard ring, something
 * was drawn. Custom renderers need two equal samples taken apart in time. Every cell is re-captured later at its
 * original position and compared again; a mismatch turns the item off for the session.
 *
 * <p>Render thread only.
 */
public final class IconAtlas {
    /** Runtime switch for A/B runs and {@code /antimatter gui on|off}. The config switch is {@link Feature#GUI_ATLAS}. */
    public static volatile boolean enabled = true;
    public static boolean capturing;
    /** Set during Gui.render. With a HUD batcher present (ImmediatelyFast), items there are its job. */
    public static boolean inHud;
    /** Draw calls issued while capturing (counted in BufferUploader and VertexBuffer.draw; only zero or not matters). */
    public static int captureDraws;
    private static Boolean hudOwned;
    /** A capture found its draws redirected (someone batches item rendering right now): no more captures this frame. */
    private static boolean redirectedThisFrame;

    private static final int GUARD = 2;
    private static final int MAX_CAPTURES_PER_FRAME = 256;
    private static final long CAPTURE_BUDGET_NS = 8_000_000L;
    private static final float[] LIGHT3D = new float[6];
    private static boolean light3dReady;
    private static Vector3f[] lightDirs;
    private static boolean lightDirsTried;

    // environment, refreshed once per frame
    private static int scale;
    private static int fbW;
    private static int fbH;
    private static int cellPx;
    private static int pageSize;
    private static int lightTexel;
    private static boolean stencilSeen;
    private static boolean frameBegun;
    private static boolean frameEnvOk;
    private static long nowMs;
    private static long frame;
    private static int generation;
    private static int reloads;
    private static int seenReloads;
    private static int blocksAtlasId;
    private static long envChangeWindowStart;
    private static int envChangesInWindow;
    private static long envQuietUntil;

    // matrices, re-validated when RenderSystem hands out new instances
    private static Matrix4f lastP;
    private static Matrix4f lastMV;
    private static boolean matricesOk;
    private static float p22;
    private static float p32;
    private static float mv32;
    private static float depthOrigin;

    // cells
    private static final Long2ObjectOpenHashMap<IconCell> CELLS = new Long2ObjectOpenHashMap<>();
    private static final ArrayList<AtlasPage> PAGES = new ArrayList<>();
    private static IconCell lruHead;
    private static IconCell lruTail;
    private static int tombstones;
    private static final Set<Item> DENIED = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<Item, int[]> CHURN = new IdentityHashMap<>();
    private static int capturesThisFrame;
    private static long captureNsThisFrame;
    private static boolean checkedThisFrame;
    private static long nextRecheckMs;
    private static final int[] TINTS = new int[32];
    private static MultiBufferSource.BufferSource captureSource;
    private static final net.neoforged.neoforge.client.GlStateBackup STATE = new net.neoforged.neoforge.client.GlStateBackup();

    private IconAtlas() {
    }

    // ------------------------------------------------------------------ entry points

    /**
     * Returns true when the icon was queued from the atlas and vanilla must not draw it. Returning false means vanilla
     * draws as usual (the caller flushes the queue first so ordering holds).
     */
    public static boolean tryDraw(GuiGraphics g, PoseStack pose, MultiBufferSource.BufferSource guiSource, boolean managed,
                                  @Nullable LivingEntity entity, @Nullable Level level, ItemStack stack, int x, int y, int seed,
                                  int guiOffset) {
        if (!enabled) {
            return fallback(GuiStats.Fallback.OFF);
        }
        beginFrame();
        if (!frameEnvOk) {
            return fallback(GuiStats.Fallback.ENV);
        }
        if (inHud && hudOwned()) {
            return fallback(GuiStats.Fallback.OWNED);
        }
        PoseStack.Pose last = pose.last();
        Matrix4f m = last.pose();
        if (!translationOnly(m) || !identity(last.normal())) {
            return fallback(GuiStats.Fallback.POSE);
        }
        float gx = m.m30() + x;
        float gy = m.m31() + y;
        if (gx != (float) Math.rint(gx) || gy != (float) Math.rint(gy) || Math.abs(gx) > 1e6f || Math.abs(gy) > 1e6f) {
            return fallback(GuiStats.Fallback.POSE);
        }
        if (!matricesOk() || GlStateManager.Viewport.x() != 0 || GlStateManager.Viewport.y() != 0
                || GlStateManager.Viewport.width() != fbW || GlStateManager.Viewport.height() != fbH) {
            return fallback(GuiStats.Fallback.ENV);
        }
        float[] c = RenderSystem.getShaderColor();
        if (c[0] != 1f || c[1] != 1f || c[2] != 1f || c[3] != 1f
                || !(RenderSystem.getShaderFogStart() == Float.MAX_VALUE || RenderSystem.getShaderFogColor()[3] == 0f)) {
            return fallback(GuiStats.Fallback.ENV);
        }
        // A cell is the item drawn with depth writes and every colour channel on, no polygon offset, no logic op;
        // captures inherit the caller's state and the proof checks colour only, so a capture made under another state
        // (a mod drawing icons with depthMask(false)) would hold no depth and hide the icon everywhere after.
        RenderSystem.backupGlState(STATE);
        if (!STATE.depthMask || !STATE.colorMaskRed || !STATE.colorMaskGreen || !STATE.colorMaskBlue || !STATE.colorMaskAlpha
                || STATE.polyOffsetFillEnabled || STATE.colorLogicEnabled) {
            return fallback(GuiStats.Fallback.ENV);
        }
        if (managed) {
            return fallback(GuiStats.Fallback.MANAGED);
        }
        Minecraft mc = Minecraft.getInstance();
        BakedModel model = mc.getItemRenderer().getModel(stack, level, entity, seed);
        ModelInfo info = ModelInfo.of(model, stack);
        if (info.kind == ModelInfo.Kind.NEVER) {
            return fallback(info.never);
        }
        if (stack.hasFoil()) {
            return fallback(GuiStats.Fallback.FOIL);
        }
        Item item = stack.getItem();
        if (DENIED.contains(item)) {
            return fallback(GuiStats.Fallback.DENIED);
        }
        if (info.blockLight && !lights3d()) {
            return fallback(GuiStats.Fallback.LIGHT);
        }
        float zItem = m.m32() + (float) (150 + (info.gui3d ? guiOffset : 0));
        if (Math.abs(zItem) > 9000f) {
            return fallback(GuiStats.Fallback.POSE);
        }

        // key
        int tintCount = info.tintIndices.length;
        if (tintCount > TINTS.length) {
            return fallback(GuiStats.Fallback.RENDER_TYPE);
        }
        long h = mix(System.identityHashCode(model) * 0x9E3779B97F4A7C15L, System.identityHashCode(item));
        if (tintCount > 0) {
            var colors = mc.getItemColors();
            for (int i = 0; i < tintCount; i++) {
                TINTS[i] = colors.getColor(stack, info.tintIndices[i]);
                h = mix(h, TINTS[i]);
            }
        }
        boolean opaque = info.kind == ModelInfo.Kind.OPAQUE;
        if (opaque) {
            h = mix(mix(h, (stack.getItem().hashCode() * 31 + java.util.Objects.hashCode(stack.getTag()))), stack.getCount());
        }

        IconCell cell = CELLS.get(h);
        if (cell != null) {
            if (!cell.matches(model, item, TINTS, tintCount, stack)) {
                return fallback(GuiStats.Fallback.COLLISION);
            }
            switch (cell.state) {
                case IconCell.VERIFIED -> {
                    // vanilla flushes whatever the GUI buffer source holds before the item: keep that order, except
                    // for decorations we deferred that this icon does not touch (no shared pixel, order is free)
                    if (!((BufferSourceAccessor) guiSource).antimatter$started().isEmpty()) {
                        int x0 = (int) gx * scale;
                        int y0 = (int) gy * scale;
                        int n = 16 * scale;
                        if (!IconDecorations.onlyOurs(guiSource) || IconDecorations.overlaps(x0, y0, x0 + n, y0 + n)) {
                            g.flush();
                        }
                    }
                    queue(cell, gx, gy, zItem);
                    recheckIfDue(cell, stack, entity, level, model, info);
                    emulateLeftovers(info);
                    GuiStats.hits++;
                    GuiStats.frameHits++;
                    return true;
                }
                case IconCell.SAMPLED -> {
                    if (cell.busy == 0 && nowMs - cell.sampledAt >= 400 && budgetLeft()) {
                        timedCapture(cell, cell, stack, entity, level, model, info, Readback.SAMPLE, null);
                    }
                    return fallback(GuiStats.Fallback.PENDING);
                }
                case IconCell.PENDING -> {
                    return fallback(GuiStats.Fallback.PENDING);
                }
                default -> {
                    boolean r = fallback(GuiStats.Fallback.REJECTED);
                    return r;
                }
            }
        }

        // miss: capture now, draw vanilla this frame, use the atlas once the proof arrives
        if (!budgetLeft()) {
            return fallback(GuiStats.Fallback.BUDGET);
        }
        if (!capturable(gx, gy)) {
            return fallback(GuiStats.Fallback.POSE);
        }
        if (churning(item)) {
            deny(item, "new icon keys every frame");
            return fallback(GuiStats.Fallback.DENIED);
        }
        cell = new IconCell(h, model, item, Arrays.copyOf(TINTS, tintCount), opaque ? stack.copy() : null, info, generation);
        if (!allocate(cell, true)) {
            return fallback(GuiStats.Fallback.FULL);
        }
        cell.gx = gx;
        cell.gy = gy;
        cell.zc = zItem;
        CELLS.put(h, cell);
        lruAddHead(cell);
        cell.lastFrame = frame;
        timedCapture(cell, cell, stack, entity, level, model, info, Readback.CAPTURE, null);
        return fallback(GuiStats.Fallback.PENDING);
    }

    /** Draws the queue if there is one. Returns true when it drew (callers that rely on a bound VAO re-bind). */
    public static boolean safeFlush(boolean deep) {
        if (IconBatch.pending == 0 || capturing || !RenderSystem.isOnRenderThread()) {
            return false;
        }
        try {
            IconBatch.flush(deep);
            return true;
        } catch (Throwable t) {
            fail(t);
            return false;
        }
    }

    /** Frame end (before the swap): draw leftovers, seal readbacks, apply finished proofs, age pages. */
    public static void endFrame() {
        if (!RenderSystem.isOnRenderThread()) {
            return;
        }
        try {
            if (IconBatch.pending > 0) {
                IconBatch.flush(true);
            }
            GuiStats.endFrame();
            inHud = false; // in case a mod cancelled Gui.render after our HEAD (its RETURN never ran)
            if (PAGES.isEmpty() && Readback.inFlight() == 0 && BLITS.isEmpty()) {
                frameBegun = false;
                frame++;
                return;
            }
            copyPending();
            Readback.issue();
            Readback.poll(IconAtlas::onResult, GUARD, false);
            if ((frame & 63) == 0) {
                ageAndTrim();
            }
        } catch (Throwable t) {
            fail(t);
        }
        frameBegun = false;
        frame++;
    }

    public static void fail(Throwable t) {
        capturing = false;
        Guard.fail(Feature.GUI_ATLAS, t);
        try {
            reset(false);
        } catch (Throwable ignored) {
        }
    }

    private static boolean hudOwned() {
        if (hudOwned == null) {
            boolean f;
            try {
                f = net.neoforged.fml.ModList.get().isLoaded("immediatelyfast");
            } catch (Throwable t) {
                f = false;
            }
            hudOwned = f;
            if (f) {
                Log.info("GUI atlas: ImmediatelyFast batches the HUD, HUD item icons stay with it (menus still use the atlas)");
            }
        }
        return hudOwned;
    }

    public static void onReload() {
        reloads++;
    }

    // ------------------------------------------------------------------ frame environment

    private static void beginFrame() {
        if (frameBegun) {
            return;
        }
        frameBegun = true;
        nowMs = Util.getMillis();
        capturesThisFrame = 0;
        captureNsThisFrame = 0;
        checkedThisFrame = false;
        redirectedThisFrame = false;
        Minecraft mc = Minecraft.getInstance();
        Window w = mc.getWindow();
        double gs = w.getGuiScale();
        int s = (int) gs;
        int texel = readLightTexel(mc);
        boolean st = stencil();
        boolean changed = s != scale || w.getWidth() != fbW || w.getHeight() != fbH || texel != lightTexel || reloads != seenReloads
                || st != stencilSeen;
        if (changed) {
            if (!PAGES.isEmpty() || !CELLS.isEmpty()) {
                if (nowMs - envChangeWindowStart > 10_000) {
                    envChangeWindowStart = nowMs;
                    envChangesInWindow = 0;
                }
                if (++envChangesInWindow > 4) {
                    // flickering light map (darkness pulses) or a resize drag: stay vanilla for a while
                    envQuietUntil = nowMs + 10_000;
                }
            }
            boolean reloaded = seenReloads != reloads;
            reset(reloaded);
            if (reloaded) {
                // captureSource stays: its render types are RenderBuffers' fixed ones, which never change, and dropping
                // it leaked its native buffers on every reload.
                ModelInfo.clear();
            }
            seenReloads = reloads;
            scale = s;
            fbW = w.getWidth();
            fbH = w.getHeight();
            lightTexel = texel;
            stencilSeen = st;
            cellPx = 16 * Math.max(1, s) + 2 * GUARD;
            int maxTex = Math.max(1024, GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE));
            pageSize = Math.min(maxTex, cellPx <= 48 ? 1024 : 2048);
            if (pageSize / cellPx < 4) {
                pageSize = Math.min(maxTex, cellPx * 8);
            }
            blocksAtlasId = mc.getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getId();
        }
        frameEnvOk = gs == s && s >= 1 && nowMs >= envQuietUntil && pageSize / cellPx >= 1;
    }

    private static int readLightTexel(Minecraft mc) {
        try {
            NativeImage img = ((LightTextureAccessor) mc.gameRenderer.lightTexture()).antimatter$pixels();
            return img.getPixelRGBA(15, 15);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static boolean matricesOk() {
        Matrix4f p = RenderSystem.getProjectionMatrix();
        Matrix4f mv = RenderSystem.getModelViewMatrix();
        if (p == lastP && mv == lastMV) {
            return matricesOk;
        }
        lastP = p;
        lastMV = mv;
        Window w = Minecraft.getInstance().getWindow();
        double gs = w.getGuiScale();
        Matrix4f xy = new Matrix4f().setOrtho(0f, (float) (w.getWidth() / gs), (float) (w.getHeight() / gs), 0f, 1000f, 3000f);
        matricesOk = p.m00() == xy.m00() && p.m11() == xy.m11() && p.m30() == xy.m30() && p.m31() == xy.m31()
                && p.m01() == 0f && p.m02() == 0f && p.m03() == 0f && p.m10() == 0f && p.m12() == 0f && p.m13() == 0f
                && p.m20() == 0f && p.m21() == 0f && p.m23() == 0f && p.m33() == 1f && p.m22() != 0f
                && translationOnly(mv) && mv.m30() == 0f && mv.m31() == 0f;
        if (matricesOk) {
            p22 = p.m22();
            p32 = p.m32();
            mv32 = mv.m32();
            depthOrigin = 0.5f * (p22 * mv32 + p32) + 0.5f;
        }
        return matricesOk;
    }

    private static boolean translationOnly(Matrix4f m) {
        return m.m00() == 1f && m.m11() == 1f && m.m22() == 1f && m.m33() == 1f
                && m.m01() == 0f && m.m02() == 0f && m.m03() == 0f && m.m10() == 0f && m.m12() == 0f && m.m13() == 0f
                && m.m20() == 0f && m.m21() == 0f && m.m23() == 0f
                && (m.properties() & Matrix4fc.PROPERTY_AFFINE) != 0;
    }

    private static boolean identity(Matrix3f n) {
        return n.m00() == 1f && n.m11() == 1f && n.m22() == 1f && n.m01() == 0f && n.m02() == 0f && n.m10() == 0f
                && n.m12() == 0f && n.m20() == 0f && n.m21() == 0f;
    }

    /** True when the shader lights are the ones Lighting.setupFor3DItems sets (the GUI default). */
    private static boolean lights3d() {
        if (!light3dReady) {
            Matrix4f mat = new Matrix4f().scaling(1.0F, -1.0F, 1.0F).rotateYXZ(1.0821041F, 3.2375858F, 0.0F)
                    .rotateYXZ((float) (-Math.PI / 8), (float) (Math.PI * 3.0 / 4.0), 0.0F);
            Vector3f a = mat.transformDirection(new Vector3f(0.2F, 1.0F, -0.7F).normalize(), new Vector3f());
            Vector3f b = mat.transformDirection(new Vector3f(-0.2F, 1.0F, 0.7F).normalize(), new Vector3f());
            LIGHT3D[0] = a.x;
            LIGHT3D[1] = a.y;
            LIGHT3D[2] = a.z;
            LIGHT3D[3] = b.x;
            LIGHT3D[4] = b.y;
            LIGHT3D[5] = b.z;
            light3dReady = true;
        }
        Vector3f[] d = lightDirs();
        if (d == null || d[0] == null || d[1] == null) {
            return false;
        }
        return d[0].x == LIGHT3D[0] && d[0].y == LIGHT3D[1] && d[0].z == LIGHT3D[2]
                && d[1].x == LIGHT3D[3] && d[1].y == LIGHT3D[4] && d[1].z == LIGHT3D[5];
    }

    private static Vector3f[] lightDirs() {
        if (!lightDirsTried) {
            lightDirsTried = true;
            try {
                Field f = RenderSystem.class.getDeclaredField("shaderLightDirections");
                f.setAccessible(true);
                lightDirs = (Vector3f[]) f.get(null);
            } catch (Throwable t) {
                Log.warn("GUI atlas: shader light directions not readable, block-lit icons stay vanilla: " + t);
            }
        }
        return lightDirs;
    }

    // ------------------------------------------------------------------ draw

    private static void queue(IconCell cell, float gx, float gy, float zItem) {
        IconBatch.prepare(depthOrigin, cell.page);
        int n = 16 * scale;
        int x0 = (int) gx * scale;
        int yTop = (int) gy * scale;
        int y0 = fbH - yTop - n;
        float ndcZ = p22 * ((zItem - cell.zc) + mv32) + p32;
        IconBatch.add(cell.page, x0, y0, x0 + n, y0 + n, fbW, fbH, ndcZ, cell.px - x0, cell.py - y0);
        touch(cell);
        cell.page.lastUsedMs = nowMs;
    }

    /** Leaves behind the GL state vanilla's item draw leaves, so code after renderItem sees no difference. */
    private static void emulateLeftovers(ModelInfo info) {
        if (!info.blockLight && !lights3d()) {
            Lighting.setupFor3DItems();
        }
        RenderSystem.disableBlend();
        if (info.translucent) {
            RenderSystem.defaultBlendFunc();
        }
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.setShaderTexture(0, blocksAtlasId);
        RenderSystem.setShaderTexture(1, 0);
        RenderSystem.setShaderTexture(2, 0);
    }

    // ------------------------------------------------------------------ capture

    private static boolean budgetLeft() {
        return !redirectedThisFrame && capturesThisFrame < MAX_CAPTURES_PER_FRAME && captureNsThisFrame < CAPTURE_BUDGET_NS;
    }

    private static void timedCapture(IconCell slotOwner, IconCell keyCell, ItemStack stack, @Nullable LivingEntity entity,
                                     @Nullable Level level, BakedModel model, ModelInfo info, int kind, @Nullable IconCell scratch) {
        long t0 = System.nanoTime();
        int result = capture(slotOwner, keyCell, stack, model, info);
        captureNsThisFrame += System.nanoTime() - t0;
        capturesThisFrame++;
        GuiStats.captures++;
        if (result == CAPTURE_REDIRECTED) {
            // nothing reached our buffer source: another mod batches item rendering right now. Not the item's
            // fault: forget this attempt (a new key retries later), keep proofs as they are, stop capturing this frame.
            redirectedThisFrame = true;
            GuiStats.redirected++;
            if (scratch != null) {
                release(scratch);
            } else if (kind == Readback.CAPTURE) {
                lruRemove(keyCell);
                CELLS.remove(keyCell.hash);
                release(keyCell);
            }
            return;
        }
        if (result != CAPTURE_OK) {
            reject(keyCell, GuiStats.Reject.TARGET);
            deny(keyCell.item, "renderer switched render target");
            if (scratch != null) {
                release(scratch);
            }
            return;
        }
        Readback.request(keyCell, kind, slotOwner.page, slotOwner.px, slotOwner.py, 16 * scale, GUARD, scratch);
    }

    private static final int[] SB = new int[4];
    private static final float[] CC = new float[4];

    // Screen-sized scratch target (colour + depth made like the main target's). Captures rasterize here at the item's
    // true window position with the true viewport, so the float arithmetic and the rasterization are vanilla's own,
    // then the cell is copied 1:1 into the atlas. Created on the first capture, freed after 10 s without captures.
    private static int scratchFbo;
    private static int scratchColor;
    private static int scratchDepth;
    private static int scratchW;
    private static int scratchH;
    private static boolean scratchStencil;
    private static long lastCaptureMs;

    private static boolean stencil() {
        try {
            return Minecraft.getInstance().getMainRenderTarget().antimatter$isStencilEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    private static void ensureScratch() {
        boolean st = stencil();
        if (scratchFbo != 0 && scratchW == fbW && scratchH == fbH && scratchStencil == st) {
            return;
        }
        freeScratch();
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        scratchColor = AtlasPage.colorTexture(fbW, fbH);
        scratchDepth = AtlasPage.depthTexture(fbW, fbH, st);
        GlStateManager._bindTexture(prevTex);
        scratchFbo = AtlasPage.framebuffer(scratchColor, scratchDepth, st);
        scratchW = fbW;
        scratchH = fbH;
        scratchStencil = st;
    }

    private static void freeScratch() {
        if (scratchFbo != 0) {
            GL30.glDeleteFramebuffers(scratchFbo);
            GlStateManager._deleteTexture(scratchColor);
            GlStateManager._deleteTexture(scratchDepth);
            scratchFbo = 0;
        }
    }

    /** Pending scratch-to-atlas copies: {srcX, srcY, side, dstX, dstY, page framebuffer}. */
    private static final ArrayList<int[]> BLITS = new ArrayList<>();

    /** Copies every captured cell from the scratch target into its atlas slot (colour and depth, 1:1). */
    static void copyPending() {
        if (BLITS.isEmpty()) {
            return;
        }
        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean[] cm = new boolean[4];
        try (var mem = org.lwjgl.system.MemoryStack.stackPush()) {
            var bb = mem.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, bb);
            for (int i = 0; i < 4; i++) {
                cm[i] = bb.get(i) != 0;
            }
        }
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glColorMask(true, true, true, true);
        GL11.glDepthMask(true);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, scratchFbo);
        for (int[] q : BLITS) {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, q[5]);
            GL30.glBlitFramebuffer(q[0], q[1], q[0] + q[2], q[1] + q[2], q[3], q[4], q[3] + q[2], q[4] + q[2],
                    GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
        }
        BLITS.clear();
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
        if (scissor) {
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
        }
        GL11.glColorMask(cm[0], cm[1], cm[2], cm[3]);
        GL11.glDepthMask(depthMask);
    }

    /** True when the item's cell (inner square plus guard ring) lies inside the framebuffer at this position. */
    private static boolean capturable(float gx, float gy) {
        int n = 16 * scale;
        int x0 = (int) gx * scale;
        int y0 = fbH - (int) gy * scale - n;
        return x0 - GUARD >= 0 && y0 - GUARD >= 0 && x0 + n + GUARD <= fbW && y0 + n + GUARD <= fbH;
    }

    /**
     * Renders the item with the exact vanilla GUI path at {@code keyCell}'s capture position (true window position,
     * true viewport, same pose arithmetic) into the scratch target, then copies the cell into {@code slotOwner}'s atlas
     * slot. Returns false when the renderer moved off our framebuffer.
     */
    private static final int CAPTURE_OK = 0;
    private static final int CAPTURE_TARGET = 1;
    private static final int CAPTURE_REDIRECTED = 2;

    private static int capture(IconCell slotOwner, IconCell keyCell, ItemStack stack, BakedModel model, ModelInfo info) {
        // HUD sprites still queued (the hotbar frame and selected slot go out right before the hotbar's items, any HUD
        // mod's blits likewise) draw now, into the frame: the first state change inside the capture would otherwise
        // draw them into the scratch target below, and the player would see the HUD without them on every frame that
        // captures an icon (the first seconds in a world).
        ee.vance.antimatter.hud.SpriteBatch.flush();
        AtlasPage page = slotOwner.page;
        int n = 16 * scale;
        int side = n + 2 * GUARD;
        int rx = (int) keyCell.gx * scale - GUARD;
        int ry = fbH - (int) keyCell.gy * scale - n - GUARD;
        ensureScratch();
        lastCaptureMs = nowMs;

        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, SB);
        GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, CC);
        float clearDepth = GL11.glGetFloat(GL11.GL_DEPTH_CLEAR_VALUE);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean[] cm = new boolean[4];
        try (var mem = org.lwjgl.system.MemoryStack.stackPush()) {
            var bb = mem.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, bb);
            for (int i = 0; i < 4; i++) {
                cm[i] = bb.get(i) != 0;
            }
        }
        for (int[] q : BLITS) {
            if (rx < q[0] + q[2] && q[0] < rx + side && ry < q[1] + q[2] && q[1] < ry + side) {
                copyPending();
                break;
            }
        }
        boolean ok;
        boolean redirected = false;
        capturing = true;
        try {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, scratchFbo);
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(rx, ry, side, side);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(true);
            GL11.glClearColor(0f, 0f, 0f, 0f);
            GL11.glClearDepth(1.0);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glColorMask(cm[0], cm[1], cm[2], cm[3]);
            GL11.glDepthMask(depthMask);

            // GuiGraphics.renderItem, verbatim except the pose starts from a plain translation of equal value
            PoseStack ps = new PoseStack();
            ps.translate(keyCell.gx + 8f, keyCell.gy + 8f, keyCell.zc);
            ps.scale(16.0F, -16.0F, 16.0F);
            boolean flat = !model.usesBlockLight();
            if (flat) {
                Lighting.setupForFlatItems();
            }
            MultiBufferSource.BufferSource src = captureSource();
            Minecraft.getInstance().getItemRenderer().render(stack, ItemDisplayContext.GUI, false, ps, src, 15728880,
                    OverlayTexture.NO_OVERLAY, model);
            int drawsBefore = captureDraws;
            RenderSystem.disableDepthTest();
            src.endBatch();
            RenderSystem.enableDepthTest();
            // no draw reached the GPU: another mod collects item rendering right now (batched for later)
            redirected = captureDraws == drawsBefore;
            if (flat) {
                Lighting.setupFor3DItems();
            }
            ok = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) == scratchFbo;
            if (ok && !redirected) {
                // the 1:1 copy into the atlas cell waits for frame end (copyPending): some drivers (llvmpipe) drain the
                // whole pipeline for a copy out of a texture rendered this frame, once per frame is enough
                BLITS.add(new int[]{rx, ry, side, slotOwner.px - GUARD, slotOwner.py - GUARD, page.fbo});
            }
        } finally {
            capturing = false;
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
            if (scissor) {
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
            } else {
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
            }
            GL11.glScissor(SB[0], SB[1], SB[2], SB[3]);
            GL11.glClearColor(CC[0], CC[1], CC[2], CC[3]);
            GL11.glClearDepth(clearDepth);
        }
        return !ok ? CAPTURE_TARGET : redirected ? CAPTURE_REDIRECTED : CAPTURE_OK;
    }

    /** A private buffer source with the GUI source's fixed buffers in the same order, so multi-type items draw in vanilla order. */
    private static MultiBufferSource.BufferSource captureSource() {
        if (captureSource == null) {
            MultiBufferSource.BufferSource gui = Minecraft.getInstance().renderBuffers().bufferSource();
            Object2ObjectLinkedOpenHashMap<RenderType, ByteBufferBuilder> fixed = new Object2ObjectLinkedOpenHashMap<>();
            for (RenderType t : ((BufferSourceAccessor) gui).antimatter$fixed().keySet()) {
                fixed.put(t, new ByteBufferBuilder(4096));
            }
            captureSource = MultiBufferSource.immediateWithBuffers(fixed, new ByteBufferBuilder(65536));
        }
        return captureSource;
    }

    private static void recheckIfDue(IconCell cell, ItemStack stack, @Nullable LivingEntity entity, @Nullable Level level,
                                     BakedModel model, ModelInfo info) {
        if (checkedThisFrame || nowMs < cell.nextCheck || nowMs < nextRecheckMs || cell.busy != 0 || !budgetLeft()) {
            return;
        }
        checkedThisFrame = true;
        // at most 4 re-checks per second: a capture can cost a pipeline drain on some drivers (llvmpipe blits)
        nextRecheckMs = nowMs + 250;
        IconCell scratch = new IconCell(0L, null, null, new int[0], null, info, generation);
        if (!allocate(scratch, false)) {
            return;
        }
        scratch.lastFrame = frame;
        cell.checks++;
        // back-off x4: opaque renderers 1 s, 4 s, 16 s, 64 s, then every 2 min; plain models 5 s, 20 s, 80 s, then every 5 min
        long base = cell.opaque() ? 1000L : 5000L;
        long cap = cell.opaque() ? 120_000L : 300_000L;
        cell.nextCheck = nowMs + Math.min(cap, base << Math.min(8, cell.checks * 2));
        timedCapture(scratch, cell, stack, entity, level, model, info, Readback.RECHECK, scratch);
    }

    // ------------------------------------------------------------------ proofs

    private static void onResult(Readback.Request r, boolean binary, boolean guardEmpty, int opaque, long hash) {
        IconCell c = r.cell();
        if (r.scratch() != null) {
            release(r.scratch());
        }
        if (c.generation != generation || c.state == IconCell.REJECTED) {
            return;
        }
        GuiStats.Reject why = !guardEmpty ? GuiStats.Reject.OVERFLOW : !binary ? GuiStats.Reject.PARTIAL_ALPHA
                : opaque == 0 ? GuiStats.Reject.EMPTY : null;
        switch (r.kind()) {
            case Readback.CAPTURE -> {
                if (why != null) {
                    reject(c, why);
                } else {
                    c.pixelHash = hash;
                    if (c.opaque()) {
                        c.state = IconCell.SAMPLED;
                        c.sampledAt = nowMs;
                    } else {
                        c.state = IconCell.VERIFIED;
                        c.nextCheck = nowMs + 5000;
                    }
                }
            }
            case Readback.SAMPLE -> {
                if (why != null) {
                    reject(c, why);
                } else if (hash != c.pixelHash) {
                    reject(c, GuiStats.Reject.UNSTABLE);
                    deny(c.item, "custom renderer output changed between samples");
                } else {
                    c.state = IconCell.VERIFIED;
                    c.nextCheck = nowMs + 1000;
                }
            }
            case Readback.RECHECK -> {
                GuiStats.revalidations++;
                if (hash != c.pixelHash) {
                    GuiStats.revalidationFails++;
                    reject(c, GuiStats.Reject.UNSTABLE);
                    deny(c.item, "icon changed on re-check");
                }
            }
            default -> {
            }
        }
    }

    private static void reject(IconCell c, GuiStats.Reject why) {
        if (c.state == IconCell.REJECTED) {
            return;
        }
        c.state = IconCell.REJECTED;
        GuiStats.reject(why);
        lruRemove(c);
        release(c);
        tombstones++;
        if (tombstones > 50_000) {
            CELLS.values().removeIf(x -> x.state == IconCell.REJECTED);
            tombstones = 0;
        }
    }

    private static void deny(Item item, String why) {
        if (item != null && DENIED.add(item)) {
            Log.info("GUI atlas: " + BuiltInRegistries.ITEM.getKey(item) + " stays vanilla for this session (" + why + ")");
            ArrayList<IconCell> hit = new ArrayList<>();
            for (IconCell c : CELLS.values()) {
                if (c.item == item && c.state != IconCell.REJECTED && c.lastFrame != frame) {
                    hit.add(c);
                }
            }
            for (IconCell c : hit) {
                reject(c, GuiStats.Reject.UNSTABLE);
            }
        }
    }

    /** True when an item makes new keys at a rate no static picture would (time-varying tint or model per frame). */
    private static boolean churning(Item item) {
        int[] w = CHURN.computeIfAbsent(item, k -> new int[3]);
        int sec = (int) (nowMs / 1000L);
        if (w[0] != sec) {
            w[2] = w[1] > 64 ? w[2] + 1 : 0;
            w[0] = sec;
            w[1] = 0;
        }
        w[1]++;
        return w[2] >= 3;
    }

    // ------------------------------------------------------------------ memory: pages, slots, LRU

    private static int maxPages() {
        long perPage = (long) pageSize * pageSize * 8;
        return (int) Math.max(1, Math.min(64, (Config.guiAtlasMB * 1024L * 1024L) / perPage));
    }

    private static boolean allocate(IconCell c, boolean mayEvict) {
        for (AtlasPage p : PAGES) {
            if (p.hasFree()) {
                p.place(c);
                return true;
            }
        }
        if (PAGES.size() < maxPages()) {
            AtlasPage p = new AtlasPage(pageSize, cellPx, GUARD, stencil());
            p.lastUsedMs = nowMs;
            PAGES.add(p);
            p.place(c);
            return true;
        }
        if (!mayEvict) {
            return false;
        }
        for (IconCell v = lruTail; v != null; v = v.prev) {
            if (v.lastFrame != frame && v.busy == 0) {
                AtlasPage p = v.page;
                lruRemove(v);
                CELLS.remove(v.hash);
                release(v);
                p.place(c);
                return true;
            }
        }
        return false;
    }

    private static void release(IconCell c) {
        if (c.page != null) {
            c.page.release(c);
        }
    }

    private static void touch(IconCell c) {
        c.lastFrame = frame;
        if (lruHead != c) {
            lruRemove(c);
            lruAddHead(c);
        }
    }

    private static void lruAddHead(IconCell c) {
        c.prev = null;
        c.next = lruHead;
        if (lruHead != null) {
            lruHead.prev = c;
        }
        lruHead = c;
        if (lruTail == null) {
            lruTail = c;
        }
    }

    private static void lruRemove(IconCell c) {
        if (c.prev != null) {
            c.prev.next = c.next;
        } else if (lruHead == c) {
            lruHead = c.next;
        }
        if (c.next != null) {
            c.next.prev = c.prev;
        } else if (lruTail == c) {
            lruTail = c.prev;
        }
        c.prev = null;
        c.next = null;
    }

    /** Pages nobody drew from for 30 s go back to the driver (cheap on iGPUs that share system memory). */
    private static void ageAndTrim() {
        // nowMs is otherwise only advanced by item draws: on screens without items nothing would ever age out.
        nowMs = Util.getMillis();
        if (scratchFbo != 0 && nowMs - lastCaptureMs > 10_000) {
            freeScratch();
        }
        for (int i = PAGES.size() - 1; i >= 0; i--) {
            AtlasPage p = PAGES.get(i);
            if (nowMs - p.lastUsedMs < 30_000) {
                continue;
            }
            boolean busy = false;
            for (IconCell c : p.slots) {
                busy |= c != null && c.busy != 0;
            }
            if (busy) {
                continue;
            }
            for (IconCell c : p.slots) {
                if (c != null) {
                    lruRemove(c);
                    CELLS.remove(c.hash);
                    p.release(c);
                }
            }
            p.delete();
            PAGES.remove(i);
        }
    }

    /** Drops every icon (GUI scale, framebuffer size, light map or resources changed). */
    public static void reset(boolean deny) {
        BLITS.clear();
        IconBatch.drop();
        Readback.clear();
        for (AtlasPage p : PAGES) {
            p.delete();
        }
        PAGES.clear();
        freeScratch();
        CELLS.clear();
        lruHead = lruTail = null;
        tombstones = 0;
        CHURN.clear();
        if (deny) {
            DENIED.clear();
        }
        generation++;
        GuiStats.resets++;
        lastP = null;
        lastMV = null;
    }

    // ------------------------------------------------------------------ helpers and stats

    private static boolean fallback(GuiStats.Fallback f) {
        GuiStats.fallback(f);
        return false;
    }

    private static long mix(long h, long v) {
        h ^= v + 0x9E3779B97F4A7C15L + (h << 6) + (h >>> 2);
        h *= 0xBF58476D1CE4E5B9L;
        return h ^ (h >>> 31);
    }

    static int scale() {
        return scale;
    }

    static int pageCount() {
        return PAGES.size();
    }

    static double megabytes() {
        long b = 0;
        for (AtlasPage p : PAGES) {
            b += p.bytesUsed();
        }
        return b / (1024.0 * 1024.0);
    }

    static int count(byte state) {
        int n = 0;
        for (IconCell c : CELLS.values()) {
            n += c.state == state ? 1 : 0;
        }
        return n;
    }

    static String deniedSummary(int max) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (Item it : DENIED) {
            if (i++ == max) {
                sb.append(", ...").append(DENIED.size() - max).append(" more");
                break;
            }
            sb.append(i > 1 ? ", " : "").append(BuiltInRegistries.ITEM.getKey(it));
        }
        return sb.toString();
    }
}

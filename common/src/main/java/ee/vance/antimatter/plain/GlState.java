package ee.vance.antimatter.plain;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.neoforged.neoforge.client.GlStateBackup;

/** Copies Minecraft's own record of the GL state out, and puts such a copy back through Minecraft's own calls. */
public final class GlState {
    private GlState() {
    }

    public static void backupGlState(GlStateBackup s) {
        RenderSystem.assertOnRenderThread();
        _backupGlState(s);
    }

    public static void restoreGlState(GlStateBackup s) {
        RenderSystem.assertOnRenderThread();
        _restoreGlState(s);
    }

    public static void _backupGlState(GlStateBackup s) {
        var b = GlStateManager.BLEND;
        s.blendEnabled = b.mode.enabled;
        s.blendSrcRgb = b.srcRgb;
        s.blendDestRgb = b.dstRgb;
        s.blendSrcAlpha = b.srcAlpha;
        s.blendDestAlpha = b.dstAlpha;
        var d = GlStateManager.DEPTH;
        s.depthEnabled = d.mode.enabled;
        s.depthMask = d.mask;
        s.depthFunc = d.func;
        s.cullEnabled = GlStateManager.CULL.enable.enabled;
        var p = GlStateManager.POLY_OFFSET;
        s.polyOffsetFillEnabled = p.fill.enabled;
        s.polyOffsetLineEnabled = p.line.enabled;
        s.polyOffsetFactor = p.factor;
        s.polyOffsetUnits = p.units;
        s.colorLogicEnabled = GlStateManager.COLOR_LOGIC.enable.enabled;
        s.colorLogicOp = GlStateManager.COLOR_LOGIC.op;
        var t = GlStateManager.STENCIL;
        s.stencilFuncFunc = t.func.func;
        s.stencilFuncRef = t.func.ref;
        s.stencilFuncMask = t.func.mask;
        s.stencilMask = t.mask;
        s.stencilFail = t.fail;
        s.stencilZFail = t.zfail;
        s.stencilZPass = t.zpass;
        s.scissorEnabled = GlStateManager.SCISSOR.mode.enabled;
        var c = GlStateManager.COLOR_MASK;
        s.colorMaskRed = c.red;
        s.colorMaskGreen = c.green;
        s.colorMaskBlue = c.blue;
        s.colorMaskAlpha = c.alpha;
    }

    public static void _restoreGlState(GlStateBackup s) {
        GlStateManager.BLEND.mode.setEnabled(s.blendEnabled);
        GlStateManager._blendFuncSeparate(s.blendSrcRgb, s.blendDestRgb, s.blendSrcAlpha, s.blendDestAlpha);
        GlStateManager.DEPTH.mode.setEnabled(s.depthEnabled);
        GlStateManager._depthMask(s.depthMask);
        GlStateManager._depthFunc(s.depthFunc);
        GlStateManager.CULL.enable.setEnabled(s.cullEnabled);
        GlStateManager.POLY_OFFSET.fill.setEnabled(s.polyOffsetFillEnabled);
        GlStateManager.POLY_OFFSET.line.setEnabled(s.polyOffsetLineEnabled);
        GlStateManager._polygonOffset(s.polyOffsetFactor, s.polyOffsetUnits);
        GlStateManager.COLOR_LOGIC.enable.setEnabled(s.colorLogicEnabled);
        GlStateManager._logicOp(s.colorLogicOp);
        GlStateManager._stencilFunc(s.stencilFuncFunc, s.stencilFuncRef, s.stencilFuncMask);
        GlStateManager._stencilMask(s.stencilMask);
        GlStateManager._stencilOp(s.stencilFail, s.stencilZFail, s.stencilZPass);
        GlStateManager.SCISSOR.mode.setEnabled(s.scissorEnabled);
        GlStateManager._colorMask(s.colorMaskRed, s.colorMaskGreen, s.colorMaskBlue, s.colorMaskAlpha);
    }
}

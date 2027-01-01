package ee.vance.antimatter.mixin.models;

import ee.vance.antimatter.entity.Models;
import ee.vance.antimatter.gl.*;
import net.minecraft.client.model.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Parts of models are placed on the CPU and go into the batches, instead of one display list and up to nine other calls each. */
@Mixin(ModelRenderer.class)
abstract class ModelRendererMixin {
    @Shadow public float rotationPointX, rotationPointY, rotationPointZ, rotateAngleX, rotateAngleY, rotateAngleZ, offsetX, offsetY, offsetZ;
    @Shadow private boolean compiled;
    @Shadow public boolean showModel, isHidden;
    @Shadow public List<ModelBox> cubeList;
    @Shadow public List<ModelRenderer> childModels;
    @Unique private Shape am$shape;

    @Shadow protected abstract void compileDisplayList(float scale);

    @Inject(method = "compileDisplayList", at = @At("HEAD"), cancellable = true)
    private void am$compile(float scale, CallbackInfo ci) {
        am$shape = Models.shape(cubeList, scale);
        compiled = true;
        ci.cancel();
    }

    /** @author Antimatter
     *  @reason one path without OpenGL calls */
    @Overwrite public void render(float scale) {
        if (isHidden || !showModel) return;
        if (!compiled) compileDisplayList(scale);
        Mat m = GL.models();
        // A joint without rotation undoes its translation on the same matrix.
        // Keep that final rounding for the next part and for a second texture pass.
        boolean turned = rotateAngleX != 0 || rotateAngleY != 0 || rotateAngleZ != 0;
        boolean shifted = offsetX != 0 || offsetY != 0 || offsetZ != 0;
        boolean pivot = rotationPointX != 0 || rotationPointY != 0 || rotationPointZ != 0;
        if (shifted) m.translate(offsetX, offsetY, offsetZ);
        if (turned) m.push();
        if (pivot) m.translate(rotationPointX * scale, rotationPointY * scale, rotationPointZ * scale);
        if (turned) Models.turn(m, rotateAngleX, rotateAngleY, rotateAngleZ);
        GL.shape(am$shape);
        if (childModels != null) for (int i = 0; i < childModels.size(); i++) childModels.get(i).render(scale);
        if (turned) m.pop();
        else if (pivot) m.translate(-rotationPointX * scale, -rotationPointY * scale, -rotationPointZ * scale);
        if (shifted) m.translate(-offsetX, -offsetY, -offsetZ);
    }

    /** @author Antimatter
     *  @reason one path without OpenGL calls */
    @Overwrite public void renderWithRotation(float scale) {
        if (isHidden || !showModel) return;
        if (!compiled) compileDisplayList(scale);
        Mat m = GL.models();
        m.push();
        m.translate(rotationPointX * scale, rotationPointY * scale, rotationPointZ * scale);
        if (rotateAngleY != 0) m.rotate(rotateAngleY * (180F / (float) Math.PI), 0, 1, 0);
        if (rotateAngleX != 0) m.rotate(rotateAngleX * (180F / (float) Math.PI), 1, 0, 0);
        if (rotateAngleZ != 0) m.rotate(rotateAngleZ * (180F / (float) Math.PI), 0, 0, 1);
        GL.shape(am$shape);
        m.pop();
    }
}

package rip.antimatter.early;

import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.EnumFacing;
import java.util.List;
import java.util.function.Supplier;

/** Each request passes to the same baked model. Release the factory once it has run. */
public final class LazyModel implements IBakedModel {
    private volatile IBakedModel value;
    private Supplier<IBakedModel> factory;
    public LazyModel(Supplier<IBakedModel> make) { factory=make; }
    private IBakedModel model() {
        IBakedModel result=value;
        if (result!=null) return result;
        synchronized (this) {
            if (value==null) {
                IBakedModel made=factory.get();
                if (made==null) throw new IllegalStateException("Model did not bake");
                value=made;
                factory=null;
            }
            return value;
        }
    }
    @Override public boolean isAmbientOcclusion(){ return model().isAmbientOcclusion(); }
    @Override public boolean isGui3d(){ return model().isGui3d(); }
    @Override public boolean isBuiltInRenderer(){ return model().isBuiltInRenderer(); }
    @Override public TextureAtlasSprite getParticleTexture(){ return model().getParticleTexture(); }
    @Override public ItemCameraTransforms getItemCameraTransforms(){ return model().getItemCameraTransforms(); }
    @Override public List<BakedQuad> getGeneralQuads() { return model().getGeneralQuads(); }
    @Override public List<BakedQuad> getFaceQuads(EnumFacing side) { return model().getFaceQuads(side); }
}

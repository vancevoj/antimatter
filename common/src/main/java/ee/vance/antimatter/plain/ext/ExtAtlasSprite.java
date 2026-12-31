package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtAtlasSprite {
    private net.minecraft.client.renderer.texture.TextureAtlasSprite self() { return (net.minecraft.client.renderer.texture.TextureAtlasSprite) this; }
    /** From 0 to 1 across the sprite. This version counts it in sixteenths. */
    default float getU(float part) { return self().getU((double) (part * 16.0F)); }
    default float getV(float part) { return self().getV((double) (part * 16.0F)); }
}

package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtSprite {
    default com.mojang.blaze3d.platform.NativeImage antimatter$getOriginalImage() { return ((net.minecraft.client.renderer.texture.SpriteContents) this).originalImage; }
}

package ee.vance.antimatter.animtex;

/** Added to TextureAtlasSprite and SpriteContents by the animtex mixin group. */
public interface SpriteSlot {
    SpriteState antimatter$anim();

    void antimatter$setAnim(SpriteState state);
}

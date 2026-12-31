package ee.vance.antimatter.animtex;

/** Added to RenderSection by the animtex mixin group: animated sprites its mesh may contain (null = never compiled by vanilla's compiler since its last origin change). */
public interface SectionSprites {
    SpriteState[] antimatter$sprites();

    void antimatter$setSprites(SpriteState[] sprites);
}

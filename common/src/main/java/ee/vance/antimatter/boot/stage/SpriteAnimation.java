package ee.vance.antimatter.boot.stage;

import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;

/** The 1.20 sprite constructor consumes these values without keeping the section. */
public interface SpriteAnimation {
    AnimationMetadataSection antimatter$animation();
}

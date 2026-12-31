package net.minecraft.client.resources;

import net.minecraft.resources.ResourceLocation;

/** A player's textures in one piece, as later versions have them. Antimatter's own, for its cape code. */
public record PlayerSkin(ResourceLocation texture, String textureUrl, ResourceLocation capeTexture, ResourceLocation elytraTexture, Object model, boolean secure) {
}

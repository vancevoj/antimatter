package net.neoforged.neoforge.client.event;

public abstract class RenderLivingEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.world.entity.LivingEntity entity;
    private final net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?> renderer;
    private final float partialTick;
    private final com.mojang.blaze3d.vertex.PoseStack poseStack;
    private final net.minecraft.client.renderer.MultiBufferSource multiBufferSource;
    private final int packedLight;
    public RenderLivingEvent(net.minecraft.world.entity.LivingEntity entity, net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?> renderer, float partialTick, com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource multiBufferSource, int packedLight) { this.entity = entity; this.renderer = renderer; this.partialTick = partialTick; this.poseStack = poseStack; this.multiBufferSource = multiBufferSource; this.packedLight = packedLight; }
    public net.minecraft.world.entity.LivingEntity getEntity() { return entity; }
    public net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?> getRenderer() { return renderer; }
    public float getPartialTick() { return partialTick; }
    public com.mojang.blaze3d.vertex.PoseStack getPoseStack() { return poseStack; }
    public net.minecraft.client.renderer.MultiBufferSource getMultiBufferSource() { return multiBufferSource; }
    public int getPackedLight() { return packedLight; }
    public static class Pre extends RenderLivingEvent implements net.neoforged.bus.api.ICancellableEvent {
        public Pre(net.minecraft.world.entity.LivingEntity entity, net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?> renderer, float partialTick, com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource multiBufferSource, int packedLight) { super(entity, renderer, partialTick, poseStack, multiBufferSource, packedLight); }
    }
    public static class Post extends RenderLivingEvent {
        public Post(net.minecraft.world.entity.LivingEntity entity, net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?> renderer, float partialTick, com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource multiBufferSource, int packedLight) { super(entity, renderer, partialTick, poseStack, multiBufferSource, packedLight); }
    }
}

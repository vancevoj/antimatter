package net.neoforged.neoforge.client.event;

public abstract class RenderFrameEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.client.DeltaTracker partialTick;
    public RenderFrameEvent(net.minecraft.client.DeltaTracker partialTick) { this.partialTick = partialTick; }
    public net.minecraft.client.DeltaTracker getPartialTick() { return partialTick; }
    public static class Pre extends RenderFrameEvent {
        public Pre(net.minecraft.client.DeltaTracker partialTick) { super(partialTick); }
    }
    public static class Post extends RenderFrameEvent {
        public Post(net.minecraft.client.DeltaTracker partialTick) { super(partialTick); }
    }
}

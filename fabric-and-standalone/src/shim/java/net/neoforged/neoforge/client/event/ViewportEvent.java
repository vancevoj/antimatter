package net.neoforged.neoforge.client.event;

public abstract class ViewportEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.client.Camera camera;
    protected ViewportEvent(net.minecraft.client.Camera camera) { this.camera = camera; }
    public net.minecraft.client.Camera getCamera() { return camera; }
    public static class ComputeCameraAngles extends ViewportEvent {
        private final float yaw, pitch;
        public ComputeCameraAngles(net.minecraft.client.Camera camera, float yaw, float pitch) { super(camera); this.yaw = yaw; this.pitch = pitch; }
        public float getYaw() { return yaw; }
        public float getPitch() { return pitch; }
    }
}

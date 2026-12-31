package net.neoforged.neoforge.client.event;

public abstract class CustomizeGuiOverlayEvent extends net.neoforged.bus.api.Event {
    public static class DebugText extends CustomizeGuiOverlayEvent {
        private final java.util.ArrayList<String> left, right;
        public DebugText(java.util.ArrayList<String> left, java.util.ArrayList<String> right) { this.left = left; this.right = right; }
        public java.util.ArrayList<String> getLeft() { return left; }
        public java.util.ArrayList<String> getRight() { return right; }
    }
}

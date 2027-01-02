package net.neoforged.neoforge.client.event;

public abstract class ClientTickEvent extends net.neoforged.bus.api.Event {
    public ClientTickEvent() {  }
    public static class Pre extends ClientTickEvent {
        public Pre() { super(); }
    }
    public static class Post extends ClientTickEvent {
        public Post() { super(); }
    }
}

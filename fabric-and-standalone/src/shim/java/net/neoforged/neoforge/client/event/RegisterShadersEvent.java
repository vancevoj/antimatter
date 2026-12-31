package net.neoforged.neoforge.client.event;

public final class RegisterShadersEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.server.packs.resources.ResourceProvider provider;
    private final java.util.function.BiConsumer<net.minecraft.client.renderer.ShaderInstance, java.util.function.Consumer<net.minecraft.client.renderer.ShaderInstance>> out;
    public RegisterShadersEvent(net.minecraft.server.packs.resources.ResourceProvider provider, java.util.function.BiConsumer<net.minecraft.client.renderer.ShaderInstance, java.util.function.Consumer<net.minecraft.client.renderer.ShaderInstance>> out) { this.provider = provider; this.out = out; }
    public net.minecraft.server.packs.resources.ResourceProvider getResourceProvider() { return provider; }
    public void registerShader(net.minecraft.client.renderer.ShaderInstance shader, java.util.function.Consumer<net.minecraft.client.renderer.ShaderInstance> loaded) { out.accept(shader, loaded); }
}

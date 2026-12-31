package net.neoforged.neoforge.common;

public final class NeoForgeConfig {
    public static final Client CLIENT = new Client();
    public static final class Client {
        public final java.util.function.Supplier<Boolean> experimentalForgeLightPipelineEnabled = () -> false;
    }
    private NeoForgeConfig() { }
}

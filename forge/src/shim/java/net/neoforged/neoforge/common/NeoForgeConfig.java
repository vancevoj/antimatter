package net.neoforged.neoforge.common;

/** The one setting of the loader Antimatter asks for, from Forge's. */
public final class NeoForgeConfig {
    public static final Client CLIENT = new Client();
    public static final class Client {
        public final java.util.function.Supplier<Boolean> experimentalForgeLightPipelineEnabled = () -> net.minecraftforge.common.ForgeConfig.CLIENT.experimentalForgeLightPipelineEnabled.get();
    }
    private NeoForgeConfig() { }
}

package net.neoforged.neoforge.client.event;

public class RegisterClientCommandsEvent extends net.neoforged.bus.api.Event {
    private final com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher;
    public RegisterClientCommandsEvent(com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher) { this.dispatcher = dispatcher; }
    public com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> getDispatcher() { return dispatcher; }
}

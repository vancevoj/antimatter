package net.neoforged.neoforge.event;

public class RegisterCommandsEvent extends net.neoforged.bus.api.Event {
    private final com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher;
    public RegisterCommandsEvent(com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher) { this.dispatcher = dispatcher; }
    public com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> getDispatcher() { return dispatcher; }
}

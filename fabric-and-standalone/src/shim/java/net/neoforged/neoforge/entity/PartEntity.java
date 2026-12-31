package net.neoforged.neoforge.entity;

/** Never used without a mod loader. */
public abstract class PartEntity<T extends net.minecraft.world.entity.Entity> extends net.minecraft.world.entity.Entity {
    protected PartEntity(T parent) { super(parent.getType(), parent.level()); }
}

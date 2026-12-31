package net.neoforged.neoforge.client.model.data;

/** Without a mod loader no block carries extra model data. */
public final class ModelData {
    public static final ModelData EMPTY = new ModelData();
    private ModelData() { }
}

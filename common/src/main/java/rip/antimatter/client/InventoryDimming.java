package rip.antimatter.client;

public final class InventoryDimming {
    private InventoryDimming() {}
    public static int shade(int color, int level) {
        int alpha = color >>> 24;
        int scaled = level <= 50 ? (alpha * level + 25) / 50
                : alpha + ((255 - alpha) * (level - 50) + 25) / 50;
        return (color & 0x00ffffff) | (scaled << 24);
    }
}

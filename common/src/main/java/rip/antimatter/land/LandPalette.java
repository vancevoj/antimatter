package rip.antimatter.land;

import java.util.HashMap;
import java.util.Map;

/** The mean colors of the pictures of blocks, seen from above: what land and buildings are made of in these versions. The colors of maps are only a few, and not those of the pictures. */
final class LandPalette {
    /** A block, then its color for every number of its data. Numbers after the last one have the first. */
    private static final String ALL = "stone 7d7d7d 997263 9f7362 b4b4b7 b7b7ba 838383 858587;dirt 866043 77563b 5b3f1d;cobblestone 7b7b7b;planks 9d804f 684e2f c4b37b 9a6e4d a95c33 3d2812;"
            + "bedrock 545454;sand dbd3a0 a95821;gravel 7f7c7b;sandstone dad29f;red_sandstone a7551e;"
            + "wool eaeced f17614 be45b4 3aafd9 f9c628 70b91a ee8dac 3f4448 8e8e87 158a91 7a2aad 35399d 724829 556e1c a12723 15151a;"
            + "stained_hardened_clay d2b2a1 a25426 96586d 716d8a ba8523 687635 a24e4f 3a2a24 876b62 575b5b 764656 4a3c5b 4d3324 4c532a 8f3d2f 251710;"
            + "hardened_clay 975d43;concrete cfd5d6 e06101 a9309f 2489c7 f1af15 5ea918 d6658f 373a3e 7d7d73 157788 64209c 2d2f8f 603c20 495b24 8e2121 080a0f;"
            + "concrete_powder e2e3e4 e38420 c154b9 4ab5d5 e9c737 7dbd2a e599b5 4d5155 9b9b94 25949d 8438b2 4649a7 7e5536 61772d a83633 191b20;coal_block 131313;"
            + "ice 7dadff;packed_ice a5c3f5;gold_block f9ec4f;iron_block dbdbdb;diamond_block 62dbd6;emerald_block 51d975;lapis_block 27438a;redstone_block ab1c09;"
            + "brick_block 936457;mossy_cobblestone 687968;obsidian 14121e;clay 9fa4b1;pumpkin c17615;melon_block 979a25;netherrack 6f3635;soul_sand 554034;"
            + "glowstone 907646;stonebrick 7a7a7a 73776a 777777 777777;mycelium 6f6469;nether_brick 2d171b;end_stone dde0a5;quartz_block ece9e2;hay_block a98c10;"
            + "farmland 4b290e;grass_path 967d47;bookshelf 9d804f;prismarine 6baa97 64a08f 3c584b;sea_lantern acc8bf;purpur_block a67aa6;end_bricks e2e7ab;"
            + "magma 874119;nether_wart_block 750607;red_nether_brick 440407;stone_slab 9f9f9f dad29f 9d804f 7b7b7b 936457 7a7a7a 2d171b ece9e2;"
            + "wooden_slab 9d804f 684e2f c4b37b 9a6e4d a95c33 3d2812;double_stone_slab 9f9f9f dad29f 9d804f 7b7b7b 936457 7a7a7a 2d171b ece9e2;"
            + "double_wooden_slab 9d804f 684e2f c4b37b 9a6e4d a95c33 3d2812;oak_stairs 9d804f;stone_stairs 7b7b7b;brick_stairs 936457;stone_brick_stairs 7a7a7a;"
            + "nether_brick_stairs 2d171b;sandstone_stairs dad29f;spruce_stairs 684e2f;birch_stairs c4b37b;jungle_stairs 9a6e4d;quartz_stairs ece9e2;"
            + "acacia_stairs a95c33;dark_oak_stairs 3d2812;red_sandstone_stairs a7551e;purpur_stairs a67aa6;";
    private static final Map<String, int[]> BLOCKS = new HashMap<>();

    static {
        for (String row : ALL.split(";")) {
            String[] s = row.split(" ");
            int[] colors = new int[s.length - 1];
            for (int i = 0; i < colors.length; i++) colors[i] = Integer.parseInt(s[i + 1], 16);
            BLOCKS.put(s[0], colors);
        }
    }

    private LandPalette() {
    }

    /** -1: not one of these. */
    static int of(String block, int data) {
        int[] c = BLOCKS.get(block.startsWith("minecraft:") ? block.substring(10) : block);
        if (c == null) return -1;
        if (block.endsWith("_slab")) data &= 7; // above it the half it is in
        return c[data < c.length ? data : 0];
    }
}

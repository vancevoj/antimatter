package ee.vance.antimatter.memory;

import com.mojang.datafixers.DataFixer;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.util.datafix.DataFixers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** The stored upgrade reads back equal to what DataFixerUpper returns for the same input, and nothing else is served. */
class DfuCacheTest {
    @TempDir
    Path tmp;

    @BeforeAll
    static void version() {
        SharedConstants.tryDetectVersion();
    }

    /** A mod inside another mod's file has no file of its own on Fabric; that must not end the fingerprint. */
    @Test
    void modsWithoutAFileOfTheirOwnCount() throws Exception {
        assertEquals("inside another file", DfuCache.DfuFingerprint.filePart(null));
        Path jar = Files.write(tmp.resolve("some.jar"), new byte[12]);
        Files.setLastModifiedTime(jar, java.nio.file.attribute.FileTime.fromMillis(86_400_000));
        assertEquals("some.jar 12 86400000", DfuCache.DfuFingerprint.filePart(jar));
        assertEquals(tmp.getFileName().toString(), DfuCache.DfuFingerprint.filePart(tmp));
        assertEquals("null", DfuCache.DfuFingerprint.filePart(Path.of("/")));
    }

    /** A 1.16.5 structure: a chest with an old-format item (damage in the tag) and a renamed block (grass_path). */
    static CompoundTag oldStructure(int damage) {
        CompoundTag t = new CompoundTag();
        t.putInt("DataVersion", 2586);
        ListTag size = new ListTag();
        size.add(IntTag.valueOf(2));
        size.add(IntTag.valueOf(1));
        size.add(IntTag.valueOf(1));
        t.put("size", size);
        ListTag palette = new ListTag();
        CompoundTag chest = new CompoundTag();
        chest.putString("Name", "minecraft:chest");
        CompoundTag props = new CompoundTag();
        props.putString("facing", "north");
        props.putString("type", "single");
        props.putString("waterlogged", "false");
        chest.put("Properties", props);
        palette.add(chest);
        CompoundTag path = new CompoundTag();
        path.putString("Name", "minecraft:grass_path");
        palette.add(path);
        t.put("palette", palette);
        ListTag blocks = new ListTag();
        CompoundTag b0 = new CompoundTag();
        b0.put("pos", pos(0));
        b0.putInt("state", 0);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", "minecraft:chest");
        ListTag items = new ListTag();
        CompoundTag item = new CompoundTag();
        item.put("Slot", ByteTag.valueOf((byte) 0));
        item.put("id", StringTag.valueOf("minecraft:diamond_sword"));
        item.put("Count", ByteTag.valueOf((byte) 1));
        CompoundTag itag = new CompoundTag();
        itag.putInt("Damage", damage);
        item.put("tag", itag);
        items.add(item);
        nbt.put("Items", items);
        b0.put("nbt", nbt);
        blocks.add(b0);
        CompoundTag b1 = new CompoundTag();
        b1.put("pos", pos(1));
        b1.putInt("state", 1);
        blocks.add(b1);
        t.put("blocks", blocks);
        t.put("entities", new ListTag());
        return t;
    }

    private static ListTag pos(int x) {
        ListTag l = new ListTag();
        l.add(IntTag.valueOf(x));
        l.add(IntTag.valueOf(0));
        l.add(IntTag.valueOf(0));
        return l;
    }

    @Test
    void storedUpgradeReadsBackEqual() throws Exception {
        DataFixer fixer = DataFixers.getDataFixer();
        CompoundTag vanilla = DataFixTypes.STRUCTURE.updateToCurrentVersion(fixer, oldStructure(5), 2586);
        // the fix really changed something: the item became components, the path block was renamed
        assertNotEquals(oldStructure(5), vanilla);
        assertTrue(vanilla.toString().contains("dirt_path"), vanilla.toString());

        Path dir = tmp.resolve("fp1");
        Files.createDirectories(dir);
        CompoundTag in = oldStructure(5);
        byte[] key = DfuCache.digest(in, 2586);
        Path file = dir.resolve("k.nbt");
        assertNull(DfuCache.read(file, key, "fp1"));
        DfuCache.store(file, key, DataFixTypes.STRUCTURE.updateToCurrentVersion(fixer, in, 2586));
        for (int i = 0; i < 200 && !Files.exists(file); i++) {
            Thread.sleep(10);
        }
        CompoundTag hit = DfuCache.read(file, key, "fp1");
        assertEquals(vanilla, hit);
        // another fingerprint or another key is never served
        assertNull(DfuCache.read(file, key, "fp2"));
        assertNull(DfuCache.read(file, DfuCache.digest(oldStructure(6), 2586), "fp1"));
    }

    @Test
    void keyFollowsContentAndVersion() throws Exception {
        assertArrayEquals(DfuCache.digest(oldStructure(5), 2586), DfuCache.digest(oldStructure(5), 2586));
        assertFalse(java.util.Arrays.equals(DfuCache.digest(oldStructure(5), 2586), DfuCache.digest(oldStructure(6), 2586)));
        assertFalse(java.util.Arrays.equals(DfuCache.digest(oldStructure(5), 2586), DfuCache.digest(oldStructure(5), 2587)));
    }

    @Test
    void damagedFileIsDroppedNotServed() throws Exception {
        Path dir = tmp.resolve("fp1");
        Files.createDirectories(dir);
        Path file = dir.resolve("k.nbt");
        Files.write(file, new byte[]{31, -117, 8, 0, 1, 2, 3});
        assertNull(DfuCache.read(file, new byte[32], "fp1"));
        assertFalse(Files.exists(file));
    }
}

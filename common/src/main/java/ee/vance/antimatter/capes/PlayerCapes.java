package ee.vance.antimatter.capes;

import com.mojang.blaze3d.platform.NativeImage;
import ee.vance.antimatter.core.Config;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;

/** Client thread owns every cache entry and texture. Workers return plain pixels only. */
public final class PlayerCapes {
    private static final int LIMIT = 128;
    private static final Map<UUID, Entry> entries = new HashMap<>();
    private static final BitSet slots = new BitSet(LIMIT);
    private static int active;
    private static long nextRequest;

    private static final class Entry {
        long expires;
        int slot = -1;
        ResourceLocation texture;
        PlayerSkin original, dressed;
        Thread job;
    }

    private PlayerCapes() {}

    /** Called only from the vanilla cape layer after visibility and model part checks. */
    public static PlayerSkin skin(UUID id, PlayerSkin original) {
        if (id.version() != 4) return original;
        Entry entry = entries.get(id);
        long now = System.nanoTime();
        if (entry == null || (entry.job == null && now - entry.expires >= 0)) {
            if (active < 2 && (nextRequest == 0 || now - nextRequest >= 0)) {
                if (entry == null && entries.size() >= LIMIT) return original;
                if (entry == null) {
                    entry = new Entry();
                    entries.put(id, entry);
                }
                request(id, entry, now);
            }
        }
        if (entry == null || entry.texture == null) return original;
        if (entry.original != original) {
            entry.dressed = new PlayerSkin(original.texture(), original.textureUrl(), entry.texture,
                    original.elytraTexture(), original.model(), original.secure());
            entry.original = original;
        }
        return entry.dressed;
    }

    private static void request(UUID id, Entry entry, long now) {
        nextRequest = now + TimeUnit.MILLISECONDS.toNanos(250);
        active++;
        var mc = Minecraft.getInstance();
        entry.job = Thread.ofVirtual().name("Antimatter cape lookup").start(() -> {
            try {
                byte[] design = CapeProtocol.design(id);
                int[] pixels = design == null ? null : CapePixels.atlas(design);
                int width = design == null ? 0 : CapePixels.width(design);
                mc.execute(() -> finish(id, entry, pixels, width, false));
            } catch (Exception unavailable) {
                mc.execute(() -> finish(id, entry, null, 0, true));
            }
        });
    }

    private static void finish(UUID id, Entry entry, int[] pixels, int width, boolean failed) {
        active--;
        if (entries.get(id) != entry) return;
        entry.job = null;
        long now = System.nanoTime();
        entry.expires = now + TimeUnit.MINUTES.toNanos(5);
        if (failed) nextRequest = now + TimeUnit.SECONDS.toNanos(30);
        if (pixels != null && id.equals(Minecraft.getInstance().getUser().getProfileId())) CapeOwner.note(id);
        if (pixels == null || !Config.showCapes) {
            release(entry);
            return;
        }
        if (entry.slot == -1) {
            entry.slot = slots.nextClearBit(0);
            slots.set(entry.slot);
            // Reuse a bounded set of render types, regardless of how many worlds the player visits.
            entry.texture = ResourceLocation.fromNamespaceAndPath("antimatter", "capes/" + entry.slot);
        }
        var image = new NativeImage(width, width / 2, false);
        try {
            for (int i = 0; i < pixels.length; i++) image.setPixelRGBA(i % width, i / width, pixels[i]);
            Minecraft.getInstance().getTextureManager().register(entry.texture, new DynamicTexture(image));
        } catch (RuntimeException failure) {
            image.close();
            release(entry);
        }
    }

    private static void release(Entry entry) {
        if (entry == null) return;
        if (entry.job != null) entry.job.interrupt();
        if (entry.texture != null) {
            Minecraft.getInstance().getTextureManager().release(entry.texture);
            slots.clear(entry.slot);
            entry.texture = null;
            entry.slot = -1;
            entry.original = entry.dressed = null;
        }
    }

    public static void prune() {
        if (entries.isEmpty()) return;
        long now = System.nanoTime();
        entries.values().removeIf(entry -> {
            if (entry.job != null || now - entry.expires < 0) return false;
            release(entry);
            return true;
        });
    }

    static void refresh(UUID id) {
        release(entries.remove(id));
        nextRequest = 0;
    }

    public static void clear() {
        entries.values().forEach(PlayerCapes::release);
        entries.clear();
        nextRequest = 0;
    }
}

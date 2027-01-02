package rip.antimatter.capes;

import rip.antimatter.early.Old;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import java.util.*;
import java.util.concurrent.TimeUnit;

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
        Thread job;
    }

    private PlayerCapes() {}

    /** Called only from the vanilla cape layer after visibility and model part checks. */
    public static ResourceLocation skin(UUID id, ResourceLocation original) {
        if (id == null || id.version() != 4 || !CapeScreen.enabled()) return original;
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
        return entry == null || entry.texture == null ? original : entry.texture;
    }

    private static void request(UUID id, Entry entry, long now) {
        nextRequest = now + TimeUnit.MILLISECONDS.toNanos(250);
        active++;
        Minecraft mc = Minecraft.getMinecraft();
        entry.job = Old.background("Antimatter cape lookup", () -> {
            try {
                byte[] design = CapeProtocol.design(id);
                int[] pixels = design == null ? null : CapePixels.atlas(design);
                int width = design == null ? 0 : CapePixels.width(design);
                mc.addScheduledTask(() -> finish(id, entry, pixels, width, false));
            } catch (Exception unavailable) {
                mc.addScheduledTask(() -> finish(id, entry, null, 0, true));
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
        if (pixels == null || !CapeScreen.enabled()) {
            release(entry);
            return;
        }
        if (entry.slot == -1) {
            entry.slot = slots.nextClearBit(0);
            slots.set(entry.slot);
            // Reuse a bounded set of render types, regardless of how many worlds the player visits.
            entry.texture = new ResourceLocation("antimatter", "capes/" + entry.slot);
        }
        DynamicTexture image = new DynamicTexture(width, width / 2);
        try {
            int[] data = image.getTextureData();
            for (int i = 0; i < pixels.length; i++) {
                int c = pixels[i];
                data[i] = c & 0xff00ff00 | c >> 16 & 255 | (c & 255) << 16;
            }
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.getTextureManager().getTexture(entry.texture) != null)
                mc.getTextureManager().deleteTexture(entry.texture);
            image.updateDynamicTexture();
            mc.getTextureManager().loadTexture(entry.texture, image);
            if (id.equals(mc.getSession().getProfile().getId())) CapeOwner.note(id);
        } catch (RuntimeException failure) {
            image.deleteGlTexture();
            release(entry);
        }
    }

    private static void release(Entry entry) {
        if (entry == null) return;
        if (entry.job != null) entry.job.interrupt();
        if (entry.texture != null) {
            Minecraft.getMinecraft().getTextureManager().deleteTexture(entry.texture);
            slots.clear(entry.slot);
            entry.texture = null;
            entry.slot = -1;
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

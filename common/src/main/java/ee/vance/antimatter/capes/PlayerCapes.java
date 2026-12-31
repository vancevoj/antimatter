package ee.vance.antimatter.capes;

import com.mojang.blaze3d.platform.NativeImage;
import ee.vance.antimatter.core.Config;
import java.util.BitSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

/** The client thread changes every cache entry and texture; other cores that read players only look. Workers return plain pixels only. */
public final class PlayerCapes {
    private static final int LIMIT = 128;
    private static final Map<UUID, Entry> entries = new ConcurrentHashMap<>();
    private static final BitSet slots = new BitSet(LIMIT);
    private static volatile int active;
    private static volatile long nextRequest;

    private static final class Entry {
        volatile long expires;
        int slot = -1;
        volatile Identifier texture;
        TextureResources pixels;
        volatile Dressed dressed;
        volatile Thread job;
    }

    private record Dressed(PlayerSkin original, PlayerSkin skin) {
    }

    private PlayerCapes() {}

    /** When a player with a cape part is read for a frame, on whichever core does it. */
    public static PlayerSkin skin(UUID id, PlayerSkin original) {
        if (id.version() != 4) return original;
        Entry entry = entries.get(id);
        long now = System.nanoTime();
        if ((entry == null || entry.job == null && now - entry.expires >= 0) && active < 2 && (nextRequest == 0 || now - nextRequest >= 0)) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.isSameThread()) ask(id);
            else mc.execute(() -> ask(id));
        }
        if (entry == null) return original;
        Identifier texture = entry.texture;
        if (texture == null) return original;
        Dressed d = entry.dressed;
        if (d == null || d.original != original) {
            entry.dressed = d = new Dressed(original, new PlayerSkin(original.body(), new ClientAsset.ResourceTexture(texture, texture), original.elytra(), original.model(), original.secure()));
        }
        return d.skin;
    }

    private static void ask(UUID id) {
        Entry entry = entries.get(id);
        long now = System.nanoTime();
        if (entry != null && (entry.job != null || now - entry.expires < 0) || active >= 2 || nextRequest != 0 && now - nextRequest < 0) return;
        if (entry == null) {
            if (entries.size() >= LIMIT) return;
            entries.put(id, entry = new Entry());
        }
        request(id, entry, now);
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
        }
        Identifier name = Identifier.fromNamespaceAndPath("antimatter", "capes/" + entry.slot);
        try (var image = new NativeImage(width, width / 2, false)) {
            for (int i = 0; i < pixels.length; i++) image.setPixelABGR(i % width, i / width, pixels[i]);
            TextureResources old = entry.pixels;
            entry.pixels = TextureResources.from2dImage(name::toString, image);
            Minecraft.getInstance().getTextureManager().registerProvider(name, new ExternalTextureProvider(entry.pixels));
            if (old != null) old.close();
            entry.texture = name;
        } catch (RuntimeException failure) {
            release(entry);
        }
    }

    private static void release(Entry entry) {
        if (entry == null) return;
        if (entry.job != null) entry.job.interrupt();
        if (entry.texture != null) {
            Minecraft.getInstance().getTextureManager().release(entry.texture);
            entry.pixels.close();
            entry.pixels = null;
            entry.texture = null;
            entry.dressed = null;
        }
        if (entry.slot != -1) slots.clear(entry.slot);
        entry.slot = -1;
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

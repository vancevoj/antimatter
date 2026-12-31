package ee.vance.antimatter.boot.stage;

import com.mojang.blaze3d.platform.NativeImage;
import ee.vance.antimatter.animtex.AnimTex;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.atlascache.NativeImageAccess;
import ee.vance.antimatter.mixin.atlascache.TextureAtlasSpriteInvoker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MipmapGenerator;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.Stitcher;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceList;
import net.minecraft.client.resources.metadata.animation.AnimationFrame;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceMetadata;
import net.neoforged.fml.loading.FMLPaths;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Stage cache for atlas stitching ({@code boot.atlasCache}): the finished result of {@code SpriteLoader.loadAndStitch}
 * (every sprite's original image and mip levels, its position, frame size and animation, the atlas size) is stored per
 * atlas under a key of every input ({@link StageKey}) and the call's own arguments (atlas, mip level, maximum texture
 * size). A repeat launch with the same key builds the same objects from the file and skips listing, reading, decoding,
 * stitching and mip generation. After loading, a background thread runs the plain load again and compares it byte for
 * byte with the file; any difference drops the cache, refuses it for this mod set, and reloads resources so the session
 * shows the fresh result.
 */
public final class AtlasCache {
    private static final int MAGIC = 0x414d4132; // "AMA2"
    private static final int VERSION = 1;
    private static final ThreadLocal<Boolean> PLAIN = ThreadLocal.withInitial(() -> false);
    private static final java.util.Set<String> opaqueLogged = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final AtomicInteger unchecked = new AtomicInteger();
    /** Classes whose code a served atlas skips; a foreign mixin in any of them keeps the cache off. */
    private static final Class<?>[] SKIPPED = {SpriteLoader.class, SpriteSourceList.class, net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader.class,
            MipmapGenerator.class, Stitcher.class};
    /** Pack sets kept (the newest); a big pack's set is about 180 MB. */
    private static final int KEEP_SETS = 2;
    /** The GUI sprite atlas's sections: animation and GUI scaling (stored as the section's own JSON). */
    private static final java.util.Set<?> GUI_SECTIONS = java.util.Set.of(AnimationMetadataSection.SERIALIZER,
            net.minecraft.client.resources.metadata.gui.GuiMetadataSection.TYPE);

    private static final AtomicInteger hits = new AtomicInteger(), misses = new AtomicInteger();
    private static final AtomicLong hitNanos = new AtomicLong(), missNanos = new AtomicLong(), storeNanos = new AtomicLong(), bytesServed = new AtomicLong();
    private static final List<Served> served = new CopyOnWriteArrayList<>();
    private static final AtomicLong TMP = new AtomicLong();
    private static volatile String refusal;
    private static volatile String foreign;
    private static volatile String verifyResult = "not run";
    private static volatile boolean verifying;
    private static volatile boolean hooked;

    private record Req(ResourceLocation loader, ResourceLocation info, int mip, int maxSize, int minW, int minH, boolean gui) {
        String id() {
            return loader + "|" + info + "|" + mip + "|" + maxSize + "|" + minW + "|" + minH + (gui ? "|gui" : "");
        }
    }

    private record Served(Req req, ResourceManager rm, Path file) {
    }

    private AtlasCache() {
    }

    /**
     * The HEAD of {@code loadAndStitch}: a future of the stored result, the plain call wrapped to store its result, or
     * null for the plain call.
     */
    public static CompletableFuture<SpriteLoader.Preparations> load(SpriteLoader self, ResourceLocation loader, int maxSize, int minW, int minH,
                                                                    ResourceManager rm, ResourceLocation info, int mip, Executor executor,
                                                                    Collection<?> sections) {
        if (PLAIN.get() || !Feature.BOOT_ATLAS_CACHE.on() || !(SpriteLoader.DEFAULT_METADATA_SECTIONS.equals(sections) || GUI_SECTIONS.equals(sections))) {
            return null;
        }
        if (!hooked) {
            hooked = true;
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class,
                    e -> tick(Minecraft.getInstance()));
        }
        Path file;
        boolean opaque;
        Req req = new Req(loader, info, mip, maxSize, minW, minH, GUI_SECTIONS.equals(sections));
        try {
            String why = refused();
            if (why != null) {
                refusal = why;
                return null;
            }
            StageKey key = StageKey.of(rm);
            file = dir().resolve(key.hex.substring(0, 32)).resolve(name(req) + ".bin");
            opaque = !key.opaque.isEmpty();
            if (opaque && opaqueLogged.add(key.hex)) {
                Log.info("Atlas cache: packs the key cannot see into (served atlases are checked every launch): " + String.join(", ", key.opaque));
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_ATLAS_CACHE, t);
            return null;
        }
        if (Files.isRegularFile(file)) {
            final Path f = file;
            final boolean check = opaque || !Files.isRegularFile(okMarker(file));
            return CompletableFuture.supplyAsync(() -> {
                long t0 = System.nanoTime();
                try {
                    SpriteLoader.Preparations p = read(f, req);
                    hits.incrementAndGet();
                    long ns = System.nanoTime() - t0;
                    hitNanos.addAndGet(ns);
                    Log.info(String.format("Atlas cache: served %s (%d sprites, %dx%d, mip %d) in %.1f ms", info, p.regions().size(), p.width(), p.height(),
                            p.mipLevel(), ns / 1e6));
                    if (check) {
                        served.add(new Served(req, rm, f));
                    } else {
                        unchecked.incrementAndGet();
                    }
                    return p;
                } catch (Throwable t) {
                    Log.error("Atlas cache: " + req.info + " could not be read, loading it the normal way", t);
                    deleteQuietly(f);
                    return null;
                }
            }, executor).thenCompose(p -> p != null ? CompletableFuture.completedFuture(p) : plain(self, rm, info, mip, executor, sections));
        }
        long t0 = System.nanoTime();
        final Path f = file;
        // The stitch result goes on at once (models bake against it while mip levels are made, as in vanilla); the
        // store runs after the mip levels, before the upload, while every image is still open.
        return plain(self, rm, info, mip, executor, sections).thenApply(p -> new SpriteLoader.Preparations(p.width(), p.height(), p.mipLevel(), p.missing(),
                p.regions(), p.readyForUpload().thenRun(() -> {
                    long ns = System.nanoTime() - t0;
                    missNanos.addAndGet(ns);
                    misses.incrementAndGet();
                    try {
                        long s0 = System.nanoTime();
                        boolean stored = store(f, req, p);
                        Log.info(String.format("Atlas cache: loaded %s the normal way (%d sprites, %dx%d, mip %d) in %.1f ms, %s", info,
                                p.regions().size(), p.width(), p.height(), p.mipLevel(), ns / 1e6,
                                stored ? String.format("stored in %.1f ms", (System.nanoTime() - s0) / 1e6) : "not stored: " + refusal));
                    } catch (Throwable t) {
                        Log.error("Atlas cache: could not store " + req.info, t);
                        deleteQuietly(f);
                    }
                })));
    }

    private static CompletableFuture<SpriteLoader.Preparations> plain(SpriteLoader self, ResourceManager rm, ResourceLocation info, int mip, Executor executor,
                                                                      Collection<?> sections) {
        PLAIN.set(true);
        try {
            @SuppressWarnings("unchecked")
            var s = (Collection<net.minecraft.server.packs.metadata.MetadataSectionSerializer<?>>) sections;
            return self.loadAndStitch(rm, info, mip, executor, s);
        } finally {
            PLAIN.set(false);
        }
    }

    // ---------------------------------------------------------------- file format

    private static boolean store(Path f, Req req, SpriteLoader.Preparations p) throws IOException {
        long t0 = System.nanoTime();
        for (TextureAtlasSprite s : p.regions().values()) {
            if (s.contents().getClass() != SpriteContents.class || s.getClass() != TextureAtlasSprite.class) {
                refusal = req.info + ": sprite " + s.contents().name() + " is a " + s.contents().getClass().getName();
                return false;
            }
        }
        String fs = fusionSprite(p);
        if (fs != null) {
            refusal = req.info + ": sprite " + fs + " has Fusion metadata";
            return false;
        }
        Files.createDirectories(f.getParent());
        prune(f.getParent());
        // Unique per write: a mod may load the same atlas twice at once (Falling Leaves does), both store the same file.
        Path tmp = f.resolveSibling(f.getFileName() + "." + ProcessHandle.current().pid() + "." + TMP.incrementAndGet() + ".tmp");
        try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            write(ch, req, p);
        }
        Files.deleteIfExists(okMarker(f));
        Files.move(tmp, f, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        storeNanos.addAndGet(System.nanoTime() - t0);
        return true;
    }

    /** Sprites in the map's own iteration order; reading them back into a new HashMap in that order gives the same order. */
    private static void write(FileChannel ch, Req req, SpriteLoader.Preparations p) throws IOException {
        ByteBuffer h = header(1 << 16);
        h.putInt(MAGIC).putInt(VERSION);
        str(h, req.id());
        h.putInt(p.width()).putInt(p.height()).putInt(p.mipLevel()).putInt(p.regions().size());
        str(h, p.missing() == null ? "" : p.missing().contents().name().toString());
        flush(ch, h);
        for (Map.Entry<ResourceLocation, TextureAtlasSprite> e : p.regions().entrySet()) {
            TextureAtlasSprite s = e.getValue();
            SpriteContents c = s.contents();
            List<int[]> frames = new ArrayList<>();
            var anim = c.metadata().getSection(AnimationMetadataSection.SERIALIZER);
            h = header(1024 + (e.getKey().toString().length() + c.name().toString().length()) * 4);
            str(h, e.getKey().toString());
            str(h, c.name().toString());
            // Serializing atlas coordinates does not draw a sprite or cache its UVs for rendering.
            AnimTex.baking(true);
            try {
                h.putInt(s.getX()).putInt(s.getY());
            } finally {
                AnimTex.baking(false);
            }
            h.putInt(c.width()).putInt(c.height());
            if (anim.isPresent()) {
                AnimationMetadataSection a = anim.get();
                a.forEachFrame((index, time) -> frames.add(new int[] {index, time}));
                h.put((byte) 1).putInt(a.getDefaultFrameTime()).put((byte) (a.isInterpolatedFrames() ? 1 : 0)).putInt(frames.size());
                if (h.remaining() < frames.size() * 8 + 1024) {
                    ByteBuffer big = header(h.position() + frames.size() * 8 + 4096);
                    h.flip();
                    big.put(h);
                    h = big;
                }
                for (int[] fr : frames) {
                    h.putInt(fr[0]).putInt(fr[1]);
                }
            } else {
                h.put((byte) 0);
            }
            if (req.gui) {
                var gui = c.metadata().getSection(net.minecraft.client.resources.metadata.gui.GuiMetadataSection.TYPE);
                if (gui.isPresent()) {
                    String json = net.minecraft.client.resources.metadata.gui.GuiMetadataSection.CODEC
                            .encodeStart(com.mojang.serialization.JsonOps.INSTANCE, gui.get()).getOrThrow().toString();
                    if (h.remaining() < json.length() * 4 + 64) {
                        ByteBuffer big = header(h.position() + json.length() * 4 + 4096);
                        h.flip();
                        big.put(h);
                        h = big;
                    }
                    h.put((byte) 1);
                    str(h, json);
                } else {
                    h.put((byte) 0);
                }
            }
            NativeImage[] mips = c.byMipLevel;
            h.putInt(mips.length);
            flush(ch, h);
            for (NativeImage img : mips) {
                h = header(16);
                h.putInt(img.getWidth()).putInt(img.getHeight()).putInt(img.format().ordinal());
                flush(ch, h);
                long len = (long) img.getWidth() * img.getHeight() * img.format().components();
                ByteBuffer px = MemoryUtil.memByteBuffer(((NativeImageAccess) (Object) img).antimatter$pixels(), (int) len);
                while (px.hasRemaining()) {
                    ch.write(px);
                }
            }
        }
        h = header(8);
        h.putInt(MAGIC);
        flush(ch, h);
    }

    private static SpriteLoader.Preparations read(Path f, Req req) throws IOException {
        List<NativeImage> made = new ArrayList<>();
        try (FileChannel ch = FileChannel.open(f, StandardOpenOption.READ)) {
            MappedByteBuffer b = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size());
            b.order(ByteOrder.LITTLE_ENDIAN);
            long base = MemoryUtil.memAddress(b);
            if (b.getInt() != MAGIC || b.getInt() != VERSION || !str(b).equals(req.id())) {
                throw new IOException("not this atlas's file");
            }
            int width = b.getInt(), height = b.getInt(), mipLevel = b.getInt(), n = b.getInt();
            String missingName = str(b);
            Map<ResourceLocation, TextureAtlasSprite> map = new HashMap<>();
            NativeImage.Format[] formats = NativeImage.Format.values();
            for (int i = 0; i < n; i++) {
                ResourceLocation key = ResourceLocation.parse(str(b));
                ResourceLocation name = ResourceLocation.parse(str(b));
                int x = b.getInt(), y = b.getInt(), fw = b.getInt(), fh = b.getInt();
                ResourceMetadata.Builder mb = new ResourceMetadata.Builder();
                boolean any = false;
                if (b.get() == 1) {
                    int def = b.getInt();
                    boolean interp = b.get() == 1;
                    int nf = b.getInt();
                    List<AnimationFrame> frames = new ArrayList<>(nf);
                    for (int k = 0; k < nf; k++) {
                        frames.add(new AnimationFrame(b.getInt(), b.getInt()));
                    }
                    mb.put(AnimationMetadataSection.SERIALIZER, new AnimationMetadataSection(frames, fw, fh, def, interp));
                    any = true;
                }
                if (req.gui && b.get() == 1) {
                    var json = com.google.gson.JsonParser.parseString(str(b));
                    mb.put(net.minecraft.client.resources.metadata.gui.GuiMetadataSection.TYPE,
                            net.minecraft.client.resources.metadata.gui.GuiMetadataSection.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, json).getOrThrow());
                    any = true;
                }
                ResourceMetadata md = any ? mb.build() : ResourceMetadata.EMPTY;
                int levels = b.getInt();
                NativeImage[] mips = new NativeImage[levels];
                for (int l = 0; l < levels; l++) {
                    int w = b.getInt(), h = b.getInt();
                    NativeImage.Format fmt = formats[b.getInt()];
                    long len = (long) w * h * fmt.components();
                    NativeImage img = new NativeImage(fmt, w, h, false);
                    made.add(img);
                    MemoryUtil.memCopy(base + b.position(), ((NativeImageAccess) (Object) img).antimatter$pixels(), len);
                    b.position((int) (b.position() + len));
                    mips[l] = img;
                }
                SpriteContents c = new SpriteContents(name, new FrameSize(fw, fh), mips[0], md);
                c.byMipLevel = mips;
                map.put(key, TextureAtlasSpriteInvoker.antimatter$new(req.loader, c, width, height, x, y));
            }
            if (b.getInt() != MAGIC) {
                throw new IOException("truncated");
            }
            bytesServed.addAndGet(ch.size());
            TextureAtlasSprite missing = missingName.isEmpty() ? null : map.get(ResourceLocation.parse(missingName));
            return new SpriteLoader.Preparations(width, height, mipLevel, missing, map, CompletableFuture.completedFuture(null));
        } catch (Throwable t) {
            for (NativeImage img : made) {
                img.close();
            }
            throw t instanceof IOException io ? io : new IOException(t);
        }
    }

    private static ByteBuffer header(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static void flush(FileChannel ch, ByteBuffer h) throws IOException {
        h.flip();
        while (h.hasRemaining()) {
            ch.write(h);
        }
    }

    private static void str(ByteBuffer b, String s) {
        byte[] u = s.getBytes(StandardCharsets.UTF_8);
        b.putInt(u.length).put(u);
    }

    private static String str(ByteBuffer b) {
        byte[] u = new byte[b.getInt()];
        b.get(u);
        return new String(u, StandardCharsets.UTF_8);
    }

    // ---------------------------------------------------------------- places, refusal

    private static Path dir() {
        return FMLPaths.GAMEDIR.get().resolve(".antimatter").resolve("stage").resolve("atlas");
    }

    /** Written after a served file was found equal to a fresh load; removed whenever the file is stored again. */
    private static Path okMarker(Path f) {
        return f.resolveSibling(f.getFileName() + ".ok");
    }

    private static String name(Req req) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StageKey.put(md, req.id());
        return HexFormat.of().formatHex(md.digest()).substring(0, 24);
    }

    /** Why this launch may not serve or store, or null. */
    private static String refused() throws Exception {
        String f = foreign;
        if (f == null) {
            f = foreignMixins();
            foreign = f;
        }
        if (!f.isEmpty()) {
            return "foreign mixins in skipped code: " + f;
        }
        Path r = dir().resolve("refused");
        if (Files.isRegularFile(r) && Files.readString(r).trim().equals(StageKey.base())) {
            return "a cached atlas differed from a fresh load with this mod set";
        }
        return null;
    }

    /**
     * Foreign mixins in code a served atlas skips: anything in the loader, the sprite list, the sprite resource loader,
     * the stitcher and the mip generator; in sprite contents only what names the mip step (its constructor, tickers
     * and uploads still run on a served atlas). Accessor-only mixins do not count. Fusion's two loader mixins are a
     * known exception: they act only on sprites with Fusion metadata, and an atlas with such a sprite is never stored
     * nor accepted by the check ({@link #fusionSprite}).
     */
    private static String foreignMixins() {
        List<String> out = new ArrayList<>();
        for (Class<?> c : SKIPPED) {
            for (String m : foreignOn(c.getName(), null)) {
                if (FUSION_MIXINS.contains(m)) {
                    fusion = true;
                } else {
                    out.add(m);
                }
            }
        }
        out.addAll(foreignOn(SpriteContents.class.getName(), "increaseMipLevel"));
        return String.join(", ", out);
    }

    private static final java.util.Set<String> FUSION_MIXINS = java.util.Set.of("com.supermartijn642.fusion.mixin.SpriteLoaderMixin",
            "com.supermartijn642.fusion.mixin.SpriteResourceLoaderMixin");
    private static volatile boolean fusion;

    private static List<String> foreignOn(String className, String mentioning) {
        List<String> out = new ArrayList<>();
        java.util.Set<org.spongepowered.asm.mixin.extensibility.IMixinInfo> mixins = new java.util.HashSet<>();
        try {
            var info = org.spongepowered.asm.mixin.transformer.ClassInfo.forName(className.replace('.', '/'));
            if (info == null) {
                return out;
            }
            mixins.addAll(info.getAppliedMixins());
            java.lang.reflect.Field f = org.spongepowered.asm.mixin.transformer.ClassInfo.class.getDeclaredField("mixins");
            f.setAccessible(true);
            if (f.get(info) instanceof java.util.Set<?> set) {
                for (Object o : set) {
                    if (o instanceof org.spongepowered.asm.mixin.extensibility.IMixinInfo mi) {
                        mixins.add(mi);
                    }
                }
            }
        } catch (Throwable t) {
            out.add("mixin list unreadable for " + className);
            return out;
        }
        for (var mi : mixins) {
            if (mi.getClassName().startsWith("ee.vance.antimatter.")) {
                continue;
            }
            org.objectweb.asm.tree.ClassNode cn;
            try {
                cn = ee.vance.antimatter.platform.Names.readable(mi.getClassName(), mi.getClassNode(0));
            } catch (Throwable t) {
                out.add(mi.getClassName() + " (unreadable)");
                continue;
            }
            if (cn == null) {
                out.add(mi.getClassName() + " (unreadable)");
                continue;
            }
            if (accessorsOnly(cn)) {
                continue;
            }
            if (mentioning == null || mentions(cn, mentioning)) {
                out.add(mi.getClassName());
            }
        }
        return out;
    }

    private static boolean accessorsOnly(org.objectweb.asm.tree.ClassNode cn) {
        if ((cn.access & org.objectweb.asm.Opcodes.ACC_INTERFACE) == 0 || cn.methods == null) {
            return false;
        }
        for (var mn : cn.methods) {
            if ((mn.access & org.objectweb.asm.Opcodes.ACC_SYNTHETIC) != 0 || mn.name.equals("<clinit>")) {
                continue;
            }
            boolean ok = false;
            for (var list : java.util.Arrays.asList(mn.visibleAnnotations, mn.invisibleAnnotations)) {
                if (list != null) {
                    for (var a : list) {
                        ok |= a.desc.equals("Lorg/spongepowered/asm/mixin/gen/Accessor;") || a.desc.equals("Lorg/spongepowered/asm/mixin/gen/Invoker;");
                    }
                }
            }
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /** Conservative: the name anywhere in a method name or an annotation value of the mixin. */
    private static boolean mentions(org.objectweb.asm.tree.ClassNode cn, String name) {
        if (cn.methods == null) {
            return true;
        }
        for (var mn : cn.methods) {
            if (mn.name.equals(name)) {
                return true;
            }
            for (var list : java.util.Arrays.asList(mn.visibleAnnotations, mn.invisibleAnnotations)) {
                if (list != null) {
                    for (var a : list) {
                        if (String.valueOf(a.values).contains(name)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** With Fusion present: the first sprite carrying Fusion metadata (its loader mixins act on those), or null. */
    private static String fusionSprite(SpriteLoader.Preparations p) {
        if (!fusion) {
            return null;
        }
        for (TextureAtlasSprite s : p.regions().values()) {
            try {
                Method m = s.contents().getClass().getMethod("fusionTextureMetadata");
                if (m.invoke(s.contents()) != null) {
                    return s.contents().name().toString();
                }
            } catch (ReflectiveOperationException e) {
                return "unreadable: " + e;
            }
        }
        return null;
    }

    /** Keeps the newest few pack sets (switching resource packs back and forth stays cached). */
    private static void prune(Path set) {
        try (Stream<Path> s = Files.list(set.getParent())) {
            List<Path> sets = s.filter(Files::isDirectory).filter(p -> !p.equals(set))
                    .sorted(Comparator.comparingLong(AtlasCache::mtime).reversed()).toList();
            for (int i = KEEP_SETS - 1; i < sets.size(); i++) {
                deleteTree(sets.get(i));
            }
            Files.setLastModifiedTime(set, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException ignored) {
            // housekeeping only
        }
    }

    private static long mtime(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    private static void deleteTree(Path p) {
        try (Stream<Path> s = Files.walk(p)) {
            s.sorted(Comparator.reverseOrder()).forEach(AtlasCache::deleteQuietly);
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static void deleteQuietly(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
            // best effort
        }
    }

    // ---------------------------------------------------------------- background check

    /** Called every client tick; starts the check once loading is over and nothing is on screen but a menu or the world. */
    public static void tick(Minecraft mc) {
        if (verifying || mc.getOverlay() != null || ee.vance.antimatter.boot.Deferred.pending()) {
            return;
        }
        if (served.isEmpty()) {
            return;
        }
        List<Served> todo = List.copyOf(served);
        served.clear(); // also lets go of the resource manager once checked
        verifying = true;
        Thread t = new Thread(() -> {
            try {
                verify(mc, todo);
            } finally {
                verifying = false;
            }
        }, "Antimatter atlas check");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static void verify(Minecraft mc, List<Served> todo) {
        long t0 = System.nanoTime();
        ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
            Thread th = new Thread(r, "Antimatter atlas check worker");
            th.setDaemon(true);
            th.setPriority(Thread.MIN_PRIORITY);
            return th;
        });
        int same = 0;
        try {
            for (Served s : todo) {
                SpriteLoader loader = new SpriteLoader(s.req.loader, s.req.maxSize, s.req.minW, s.req.minH);
                SpriteLoader.Preparations fresh;
                PLAIN.set(true);
                try {
                    @SuppressWarnings("unchecked")
                    var sections = (Collection<net.minecraft.server.packs.metadata.MetadataSectionSerializer<?>>) (s.req.gui ? GUI_SECTIONS
                            : SpriteLoader.DEFAULT_METADATA_SECTIONS);
                    fresh = loader.loadAndStitch(s.rm, s.req.info, s.req.mip, pool, sections).thenCompose(SpriteLoader.Preparations::waitForUpload).join();
                } finally {
                    PLAIN.set(false);
                }
                Path check = s.file.resolveSibling(s.file.getFileName() + ".check");
                try {
                    try (FileChannel ch = FileChannel.open(check, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                        write(ch, s.req, fresh);
                    }
                    long at = Files.mismatch(check, s.file);
                    String fs = fusionSprite(fresh);
                    if (at != -1 || fs != null) {
                        mismatch(mc, s, at != -1 ? "differs at byte " + at : "has a sprite with Fusion metadata (" + fs + ")");
                        return;
                    }
                    same++;
                    try {
                        Files.writeString(okMarker(s.file), "checked equal to a fresh load\n");
                    } catch (IOException ignored) {
                        // checked again next launch
                    }
                } finally {
                    deleteQuietly(check);
                    for (TextureAtlasSprite sp : fresh.regions().values()) {
                        sp.contents().close();
                    }
                }
            }
            verifyResult = String.format("%d of %d served atlases equal to a fresh load (checked in %.1f s after loading)", same, todo.size(),
                    (System.nanoTime() - t0) / 1e9);
            Log.info("Atlas cache check: " + verifyResult);
        } catch (Throwable t) {
            // A reload in between closes the resource manager: inconclusive, the cache stays.
            verifyResult = "inconclusive: " + t;
            Log.warn("Atlas cache check inconclusive: " + t);
        } finally {
            pool.shutdown();
        }
    }

    private static void mismatch(Minecraft mc, Served s, String what) {
        verifyResult = "MISMATCH " + s.req.info + " " + what + ": cache dropped, resources reloaded";
        Log.warn("Atlas cache check: " + s.req.info + " " + what + " from a fresh load; the cache is dropped and refused for this mod set, resources reload");
        try {
            deleteTree(dir());
            Files.createDirectories(dir());
            Files.writeString(dir().resolve("refused"), StageKey.base());
        } catch (Throwable t) {
            Log.error("Atlas cache: could not write the refusal", t);
        }
        Guard.disable(Feature.BOOT_ATLAS_CACHE, "a cached atlas differed from a fresh load");
        mc.execute(mc::reloadResourcePacks);
    }

    public static String report() {
        String r = refusal;
        return String.format("Atlas cache: %d served (%.0f ms, %.1f MB, %d already checked), %d loaded and stored (%.0f ms load, %.0f ms store)%s; check: %s",
                hits.get(), hitNanos.get() / 1e6, bytesServed.get() / 1e6, unchecked.get(), misses.get(), missNanos.get() / 1e6, storeNanos.get() / 1e6,
                r == null ? "" : "; refused: " + r, verifyResult);
    }
}

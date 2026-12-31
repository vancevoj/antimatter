package ee.vance.antimatter.boot;

import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.datafixers.util.Either;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.LogoRenderer;
import net.minecraft.client.gui.font.AtlasGlyphProvider;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.providers.GlyphProviderDefinition;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.Panorama;
import net.minecraft.client.renderer.texture.CubemapTextureProvider;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureProvider;
import net.minecraft.client.renderer.texture.TextureProvider2d;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.client.resources.SplashManager;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.client.resources.language.LanguageInfo;
import net.minecraft.client.resources.language.LanguageManager;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.data.AtlasIds;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import net.minecraft.util.Unit;
import net.minecraft.util.Util;
import net.minecraft.util.profiling.Profiler;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Stream;

/**
 * The first loading of resources in two parts. First what the title screen and its menus show: language, the textures of the title, the
 * pipelines of the interface, its atlas, the small fonts, the yellow line. {@link #done()} is the end of that part, so the title opens there.
 * Everything else goes on behind it: other atlases, models, entities, particles, sounds, the pipelines of the world, the large font.
 *
 * <p>The game's three largest listeners do both kinds of work, so they are taken apart here; every other one runs its own code. What the
 * second part has to do on the game thread waits in {@link #steps} and is done in small pieces between frames ({@link FirstLoad}); its
 * listeners are put in one after the other in the game's order.
 */
public final class SplitLoad implements ReloadInstance {
    /** Pipelines the title and the menus draw with; anything else they should need is compiled when it is asked for, as always. */
    private static List<PipelineCache.Key> titlePipelines() {
        List<PipelineCache.Key> out = new ArrayList<>();
        for (GuiPipeline p : List.of(GuiPipeline.DEFAULT, GuiPipeline.TEXTURED, GuiPipeline.TEXT, GuiPipeline.TEXTURED_PREMULTIPLIED_ALPHA, GuiPipeline.OPAQUE_TEXTURED_BACKGROUND))
            out.add(new PipelineCache.Key(p.pipeline(), RenderPassLayouts.COLOR_ONLY.subpass(0)));
        out.add(new PipelineCache.Key(RenderPipelines.PANORAMA, RenderPassLayouts.COLOR_ONLY.subpass(0)));
        out.add(new PipelineCache.Key(RenderPipelines.ANIMATE_SPRITE_BLIT, RenderPassLayouts.COLOR_ONLY.subpass(0)));
        return out;
    }

    /** Work for the game thread that the title does not need. */
    final ConcurrentLinkedQueue<Runnable> steps = new ConcurrentLinkedQueue<>();
    /** The opened packs this load reads from. */
    final List<PackResources> packs;
    private final Lanes lanes;
    private final Executor first, rest, game, threads, gameThread;
    private final Thread main = Thread.currentThread();
    private final ResourceManager manager;
    private final PreparableReloadListener.SharedState state;
    private final LanguageManager languages;
    private final TextureManager textures;
    private final ShaderManager shaders;
    private final AtlasManager atlases;
    private final FontManager fonts;
    private final Shaders pipelines;
    private final CompletableFuture<Void> language;
    private final CompletableFuture<Map<SpriteId, TextureAtlasSprite>> gui;
    private final CompletableFuture<Void> font;
    private final Map<AtlasManager.PendingStitch, CompletableFuture<?>> otherAtlases = new LinkedHashMap<>();
    private final Map<Identifier, CompletableFuture<TextureContents>> pictures = new HashMap<>();
    private CompletableFuture<List<Object>> title, all;
    /** What the loading screen waits for: the title's part, or the whole load in the game's order when that part failed. */
    private final CompletableFuture<Object> outcome = new CompletableFuture<>();
    private volatile ReloadInstance ordinary;
    private final AtomicInteger begun = new AtomicInteger(), ended = new AtomicInteger();
    private volatile boolean stopped;

    /**
     * Begins while the game is still being put together: the resource packs are chosen and these five are there, all the title waits for.
     * {@link #go} says what else there is to load.
     */
    SplitLoad(List<PackResources> packs, LanguageManager languages, TextureManager textures, ShaderManager shaders, AtlasManager atlases, FontManager fonts, Executor threads, Executor game) {
        this.packs = packs;
        this.languages = languages;
        this.textures = textures;
        this.shaders = shaders;
        this.atlases = atlases;
        this.fonts = fonts;
        this.threads = threads;
        gameThread = game;
        manager = new MultiPackResourceManager(PackType.CLIENT_RESOURCES, packs);
        lanes = new Lanes(threads, Runtime.getRuntime().availableProcessors() / 2);
        first = r -> {
            begun.incrementAndGet();
            lanes.first(() -> {
                r.run();
                ended.incrementAndGet();
            });
        };
        rest = lanes::rest;
        this.game = r -> {
            begun.incrementAndGet();
            game.execute(() -> {
                if (!stopped) r.run();
                ended.incrementAndGet();
            });
        };
        state = new PreparableReloadListener.SharedState(manager);
        atlases.prepareSharedState(state);
        // the longest ones first
        picture(Identifier.withDefaultNamespace("textures/gui/title/background/panorama"), new CubemapTextureProvider());
        for (Identifier id : List.of(LogoRenderer.MINECRAFT_LOGO, LogoRenderer.MINECRAFT_EDITION, Panorama.PANORAMA_OVERLAY)) picture(id, TextureProvider2d.INSTANCE);
        pipelines = new Shaders();
        language = language(languages);
        gui = interfaceAtlas();
        largeFonts = Feature.BOOT_FONT.on() ? largeFonts() : null;
        CompletableFuture<FontManager.Preparation> read = fonts.prepare(manager, first);
        read.whenComplete((v, e) -> largeFonts = null);
        font = read.thenCombine(gui, (f, g) -> f).thenAcceptAsync(f -> fonts.apply(f, Profiler.get()), this.game);
        for (AtlasManager.PendingStitch p : state.get(AtlasManager.PENDING_STITCH).pendingStitches) if (!p.entry().config().definitionLocation().equals(AtlasIds.GUI)) otherAtlases.put(p, read(p, rest));
    }

    /** The game has all its listeners and begins to load. False: they are not the ones this load knows how to take apart. */
    boolean go(List<PreparableReloadListener> listeners, CompletableFuture<Unit> before) {
        if (!listeners.containsAll(List.of(languages, textures, shaders, atlases, fonts)) || one(listeners, SplashManager.class) == null) return false;
        for (PreparableReloadListener l : listeners) if (l != atlases) l.prepareSharedState(state);
        List<CompletableFuture<?>> title = new ArrayList<>(List.of(before, language, pipelines.title, gui, font)), all = new ArrayList<>();
        textures(title);
        title.add(one(listeners, SplashManager.class).reload(state, first, now(), game));
        this.title = sequence(title);
        this.title.whenComplete((v, e) -> {
            if (e == null) {
                int threads = Runtime.getRuntime().availableProcessors() - 1;   // as many as the game makes; one in four stays free for what the player does
                lanes.open(Math.max(1, threads - Math.max(1, threads / 4)));
                outcome.complete(v);
            } else gameThread.execute(() -> instead(listeners, before, e));
        });

        // from here on everything waits for the title before it touches the game thread
        CompletableFuture<?> open = this.title;
        all.add(open);
        List<PipelineCache.Key> keys = Stream.concat(RenderPipelines.staticPipelinesToPrecompile(), RenderPipelines.dynamicPipelinesToPrecompile(ShaderManager.preparePipelineCompilationContext())).distinct().toList();
        all.add(open.thenComposeAsync(v -> pipelines.others(keys), rest));
        all.add(open.thenComposeAsync(v -> characters(), rest));
        SoundManager sounds = one(listeners, SoundManager.class);
        if (sounds != null) all.add(sounds(sounds, open));   // a click makes its sound as early as possible
        CompletableFuture<?> last = otherAtlases(open);
        all.add(last);
        for (PreparableReloadListener l : listeners) {
            if (l == languages || l == textures || l == shaders || l == atlases || l == fonts || l == sounds || l.getClass() == SplashManager.class) continue;
            if (l.getClass() == EntityRenderDispatcher.class || l.getClass() == BlockEntityRenderDispatcher.class) last = last.thenRunAsync(() -> ((ResourceManagerReloadListener) l).onResourceManagerReload(manager), rest);   // models put together from parts, nothing for the graphics card
            else last = l.reload(state, rest, after(last), later(l.getName()));
            all.add(last);
        }
        this.all = sequence(all);
        return true;
    }

    /** The title's part failed, through a resource pack or through us: everything once more in the game's own order. If that fails too, the game knows what to do. */
    private void instead(List<PreparableReloadListener> listeners, CompletableFuture<Unit> before, Throwable why) {
        FirstLoad.failed(this, why);
        quiet();
        ReloadInstance o = ordinary = SimpleReloadInstance.of(manager, listeners, threads, gameThread, before);
        o.done().whenComplete((v, e) -> {
            if (e == null) outcome.complete(v);
            else outcome.completeExceptionally(e);
        });
    }

    /** One thing of the second part for the game thread. The name is for the log. */
    private record Step(String name, Runnable work) implements Runnable {
        @Override
        public void run() {
            work.run();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private Executor later(String name) {
        return r -> {
            steps.add(new Step(name, r));
            LockSupport.unpark(main);
        };
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<List<Object>> sequence(List<CompletableFuture<?>> parts) {
        return Util.sequenceFailFast((List<CompletableFuture<Object>>) (List<?>) parts);
    }

    private static <L> L one(List<PreparableReloadListener> listeners, Class<L> type) {
        for (PreparableReloadListener l : listeners) if (l.getClass() == type) return type.cast(l);
        return null;
    }

    /** No waiting for each other: nothing was there before that would have to stay whole. */
    private static PreparableReloadListener.PreparationBarrier now() {
        return new PreparableReloadListener.PreparationBarrier() {
            @Override
            public <T> CompletableFuture<T> wait(T t) {
                return CompletableFuture.completedFuture(t);
            }
        };
    }

    private static PreparableReloadListener.PreparationBarrier after(CompletableFuture<?> before) {
        return new PreparableReloadListener.PreparationBarrier() {
            @Override
            public <T> CompletableFuture<T> wait(T t) {
                return before.thenApply(v -> t);
            }
        };
    }

    // ---- the pictures of the title

    private void picture(Identifier id, TextureProvider<TextureContents, TextureResources> how) {
        pictures.put(id, CompletableFuture.supplyAsync(() -> {
            try {
                return how.prepareState(manager, id);
            } catch (FileNotFoundException e) {
                return how.missingState();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, first));
    }

    /** Everything the game has registered by now; each goes in as soon as it is read. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void textures(List<CompletableFuture<?>> title) {
        for (Map.Entry<Identifier, TextureManager.Entry<?, ?>> e : textures.byPath.entrySet()) {
            TextureManager.Entry t = e.getValue();
            CompletableFuture<?> read = pictures.get(e.getKey());
            if (read != null && (t.provider.getClass() == TextureProvider2d.class || t.provider.getClass() == CubemapTextureProvider.class)) {
                pictures.remove(e.getKey());
                t.discardPendingReload(t.pendingReload);
                t.pendingReload = read;
            } else read = t.scheduleLoad(manager, first);
            CompletableFuture<?> r = read;
            title.add(r.thenRunAsync(() -> {
                if (t.pendingReload == r) t.finishReload();
            }, game));
        }
        for (CompletableFuture<TextureContents> p : pictures.values()) p.thenAccept(TextureContents::close);   // nobody wants them
        pictures.clear();
    }

    // ---- language: read on another core, put in on the game thread

    private CompletableFuture<Void> language(LanguageManager l) {
        record Read(Map<String, LanguageInfo> languages, ClientLanguage texts) {
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                Map<String, LanguageInfo> languages = LanguageManager.extractLanguages(manager.listPacks());
                List<String> stack = new ArrayList<>(List.of("en_us"));
                boolean rightToLeft = false;
                LanguageInfo mine = l.getSelected().equals("en_us") ? null : languages.get(l.getSelected());
                if (mine != null) {
                    stack.add(l.getSelected());
                    rightToLeft = mine.bidirectional();
                }
                return new Read(languages, ClientLanguage.loadFrom(manager, stack, rightToLeft));
            } catch (Exception e) {
                return null;   // the game's own code shows what is wrong
            }
        }, first).thenAcceptAsync(r -> {
            if (r == null) {
                l.onResourceManagerReload(manager);
                return;
            }
            l.languages = r.languages;
            Language.inject(r.texts);
            l.reloadCallback.accept(r.texts);
        }, game);
    }

    // ---- pipelines

    private final class Shaders {
        final PipelineBuilder builder = RenderSystem.getPipelineBuilder();
        final CompletableFuture<Void> title;
        ShaderManager.Configs configs;
        PipelineCache cache;

        Shaders() {
            CompletableFuture<List<PipelineCache.Key>> mine = CompletableFuture.supplyAsync(SplitLoad::titlePipelines, first);
            title = CompletableFuture.supplyAsync(() -> ShaderManager.loadConfigs(manager), first).thenCombine(mine, (c, keys) -> {
                configs = c;
                return keys;
            }).thenCompose(keys -> {
                List<CompletableFuture<CompiledRenderPipeline.Pending>> made = new ArrayList<>();
                for (PipelineCache.Key k : keys) made.add(builder.compilePipeline(k.pipeline(), k.subpass(), configs, first));
                return Util.sequence(made);
            }).thenAcceptAsync(made -> {
                PipelineCache p = new PipelineCache(builder, configs);
                List<PipelineCache.Key> keys = mine.join();
                for (int i = 0; i < keys.size(); i++) insert(p, keys.get(i), made.get(i));
                shaders.postChains.close();
                shaders.postChains = shaders.new PostChainCache(configs);
                PipelineCache old = RenderSystem.setCurrentPipelineCache(p);
                if (old != null) old.close();
                cache = p;
            }, game);
        }

        private void insert(PipelineCache p, PipelineCache.Key k, CompiledRenderPipeline.Pending pending) {
            CompiledRenderPipeline c = pending.finishCompile();
            if (c == null) throw new RuntimeException("Failed to load required shader programs:\n - " + k.pipeline().getLocation());
            if (p.cache.containsKey(k)) c.close();   // somebody needed it earlier
            else p.insert(k, c);
        }

        CompletableFuture<?> others(List<PipelineCache.Key> keys) {
            List<CompletableFuture<?>> made = new ArrayList<>();
            Set<PipelineCache.Key> there = Set.copyOf(titlePipelines());
            for (PipelineCache.Key k : keys) {
                if (there.contains(k)) continue;
                made.add(builder.compilePipeline(k.pipeline(), k.subpass(), configs, rest).thenAcceptAsync(c -> insert(cache, k, c), later("pipeline")));
            }
            return CompletableFuture.allOf(made.toArray(CompletableFuture[]::new));
        }
    }

    // ---- atlases

    private CompletableFuture<Map<SpriteId, TextureAtlasSprite>> interfaceAtlas() {
        AtlasManager.PendingStitch gui = null;
        for (AtlasManager.PendingStitch p : state.get(AtlasManager.PENDING_STITCH).pendingStitches) if (p.entry().config().definitionLocation().equals(AtlasIds.GUI)) gui = p;
        AtlasManager.PendingStitch g = gui;
        return read(g, first).thenApplyAsync(v -> {
            Map<SpriteId, TextureAtlasSprite> sprites = new HashMap<>();
            g.joinAndUpload(sprites);
            atlases.spriteLookup = sprites;
            return sprites;
        }, game);
    }

    /** Complete when the atlas can go to the graphics card. */
    private CompletableFuture<?> read(AtlasManager.PendingStitch p, Executor on) {
        p.entry().scheduleLoad(manager, on, atlases.maxMipmapLevels).whenComplete((v, e) -> {
            if (v != null) p.preparations().complete(v);
            else p.preparations().completeExceptionally(e);
        });
        return p.preparations().thenCompose(SpriteLoader.Preparations::readyForUpload);
    }

    private CompletableFuture<?> otherAtlases(CompletableFuture<?> open) {
        List<CompletableFuture<?>> parts = new ArrayList<>();
        Map<SpriteId, TextureAtlasSprite> sprites = new HashMap<>();   // only the game thread writes to it
        otherAtlases.forEach((p, read) -> parts.add(read.thenCombine(open, (x, y) -> x).thenRunAsync(() -> p.joinAndUpload(sprites), later(p.entry().config().definitionLocation().toString()))));
        return CompletableFuture.allOf(parts.toArray(CompletableFuture[]::new)).thenRunAsync(() -> {
            sprites.putAll(gui.join());
            atlases.spriteLookup = sprites;
            atlases.forEach((id, atlas) -> fonts.atlasProviders.computeIfAbsent(id, i -> new AtlasGlyphProvider(atlas)));
        }, later("sprites"));
    }

    // ---- sounds: the device is opened on another core, that alone takes longer than a frame

    private CompletableFuture<?> sounds(SoundManager s, CompletableFuture<?> open) {
        return CompletableFuture.supplyAsync(() -> s.prepare(manager, Profiler.get()), rest).thenCombine(open, (p, v) -> p)
                .thenAcceptAsync(p -> p.apply(s.registry, s.soundCache, s.soundEngine), later("sounds")).thenRunAsync(s.soundEngine::reload, rest);
    }

    // ---- the large font

    private CompletableFuture<?> characters() {
        List<CompletableFuture<?>> parts = new ArrayList<>();
        for (FontSet f : List.copyOf(fonts.fontSets.values())) {
            List<CompletableFuture<GlyphProvider>> files = new ArrayList<>();
            for (GlyphProvider.Conditional c : f.allProviders) if (c.provider() instanceof LateFont l) files.add(l.whenThere());
            if (files.isEmpty()) continue;
            Minecraft mc = Minecraft.getInstance();
            parts.add(CompletableFuture.allOf(files.toArray(CompletableFuture[]::new)).thenApplyAsync(v -> {
                List<GlyphProvider.Conditional> whole = new ArrayList<>();
                for (GlyphProvider.Conditional c : f.allProviders) {
                    if (!(c.provider() instanceof LateFont l)) whole.add(c);
                    else if (l.real() != null) whole.add(new GlyphProvider.Conditional(l.real(), c.filter()));
                }
                return FontPrep.select(whole, FontManager.getFontOptions(mc.options));
            }, rest).thenAcceptAsync(s -> {
                f.allProviders = s.providers();
                if (!s.options().equals(FontManager.getFontOptions(mc.options))) {   // changed meanwhile
                    f.reload(FontManager.getFontOptions(mc.options));
                    return;
                }
                // the characters baked so far are the right ones and stay
                f.activeProviders = s.active();
                f.glyphsByWidth.clear();
                f.glyphsByWidth.putAll(s.byWidth());
            }, later("font")));
        }
        return CompletableFuture.allOf(parts.toArray(CompletableFuture[]::new));
    }

    /** Set while the fonts of the title are read: the threads that read the large ones, which nobody waits for. */
    static volatile Executor largeFonts;

    public static Either<GlyphProviderDefinition.Loader, GlyphProviderDefinition.Reference> lateFont(Either<GlyphProviderDefinition.Loader, GlyphProviderDefinition.Reference> own) {
        Executor e = largeFonts;
        return e == null ? own : own.mapLeft(l -> m -> {
            LateFont f = new LateFont(l, m);
            e.execute(f::read);
            return f;
        });
    }

    /** Those of the second part, unless the player's language is written with the large font. */
    private Executor largeFonts() {
        String language = Minecraft.getInstance().options.languageCode;
        for (String l : List.of("zh", "ja", "ko", "lzh", "ar", "fa", "th", "hi", "ta", "kn", "ml", "vi", "yi", "he", "ry")) if (language.startsWith(l)) return first;
        return rest;
    }

    // ---- what the game asks

    /** The first part: the loading screen ends with it. */
    @Override
    public CompletableFuture<?> done() {
        return outcome;
    }

    /** The first part went well and is over. */
    boolean open() {
        return title != null && title.isDone() && !title.isCompletedExceptionally();
    }

    CompletableFuture<?> all() {
        return all;
    }

    @Override
    public float getActualProgress() {
        ReloadInstance o = ordinary;
        if (o != null) return o.getActualProgress();
        return title != null && title.isDone() ? 1 : Math.min(1, (float) ended.get() / Math.max(1, begun.get()));
    }

    /** Nothing of this load happens any more: another one takes its place, or the game closes. */
    void stop() {
        stopped = true;
        largeFonts = null;
        lanes.close();
        steps.clear();
    }

    /** After {@link #stop}: nobody reads what this load made any more. */
    void quiet() {
        lanes.quiet();
    }
}

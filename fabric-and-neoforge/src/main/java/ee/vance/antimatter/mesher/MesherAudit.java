package ee.vance.antimatter.mesher;

import ee.vance.antimatter.core.Log;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The fast mesher reimplements vanilla methods instead of calling them. A foreign mixin into one of those methods would
 * be skipped, so before the first use every such method is checked for foreign mixins; any hit keeps the mesher off for
 * the session (vanilla's compile runs as before). Methods the mesher still calls (block and model hooks) are not
 * listed: their mixins keep working.
 */
final class MesherAudit {
    private MesherAudit() {
    }

    /** Class to the method names the mesher replaces ("*" = the whole class). */
    private static final Map<String, Set<String>> REPLACED = Map.ofEntries(
            Map.entry("net.minecraft.client.renderer.chunk.SectionCompiler", Set.of("compile", "getOrBeginLayer")),
            Map.entry("net.minecraft.client.renderer.block.ModelBlockRenderer", Set.of("tesselateBlock", "tesselateWithAO", "tesselateWithoutAO",
                    "renderModelFaceAO", "renderModelFaceFlat", "calculateShape", "enableCaching", "clearCache")),
            Map.entry("net.minecraft.client.renderer.block.ModelBlockRenderer$AmbientOcclusionFace", Set.of("*")),
            Map.entry("net.minecraft.client.renderer.block.ModelBlockRenderer$Cache", Set.of("*")),
            Map.entry("net.neoforged.neoforge.client.model.lighting.LightPipelineAwareModelBlockRenderer", Set.of("tesselateWithAO", "tesselateWithoutAO")),
            Map.entry("net.minecraft.client.renderer.block.BlockRenderDispatcher", Set.of("renderBatched", "getBlockModel")),
            Map.entry("net.minecraft.client.renderer.chunk.RenderChunkRegion", Set.of("getBlockState", "getFluidState", "getShade",
                    "getBlockEntity", "getBlockTint", "getModelData", "getChunk", "index")),
            Map.entry("net.minecraft.client.renderer.chunk.RenderChunk", Set.of("*")),
            Map.entry("net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase", Set.of("getRenderShape")),
            Map.entry("net.minecraft.client.renderer.block.BlockModelShaper", Set.of("getBlockModel")),
            Map.entry("net.neoforged.neoforge.client.ClientHooks", Set.of("calculateFaceWithoutAO")),
            Map.entry("net.minecraft.client.multiplayer.ClientLevel", Set.of("getShade")),
            Map.entry("net.minecraft.client.renderer.chunk.VisGraph", Set.of("*")));

    /** Face culling: when hooked, every face test is vanilla's Block.shouldRenderFace and no culling shortcut is used. */
    private static final Map<String, Set<String>> CULL = Map.of(
            "net.minecraft.world.level.block.Block", Set.of("shouldRenderFace"),
            "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase", Set.of("getFaceOcclusionShape", "canOcclude", "isSolidRender", "skipRendering",
                    "hasDynamicShape"),
            "net.minecraft.world.level.block.state.BlockBehaviour", Set.of("skipRendering"),
            "net.neoforged.neoforge.common.extensions.IBlockExtension", Set.of("hidesNeighborFace"),
            "net.neoforged.neoforge.common.extensions.IBlockStateExtension", Set.of("hidesNeighborFace", "supportsExternalFaceHiding"));

    /** Light colors: when LevelRenderer.getLightColor is hooked, every light color is asked from it (cached per position like vanilla's AO cache). */
    private static final Map<String, Set<String>> LIGHT_COLOR = Map.of(
            "net.minecraft.client.renderer.LevelRenderer", Set.of("getLightColor"));

    static boolean cullHooked() {
        return report(find(CULL), "face culling", "every face is tested by vanilla's Block.shouldRenderFace");
    }

    static boolean lightColorHooked() {
        return report(find(LIGHT_COLOR), "light colors", "every light color comes from vanilla's LevelRenderer.getLightColor");
    }

    private static boolean report(List<String> hits, String what, String then) {
        if (!hits.isEmpty()) {
            Log.info("Mesher: " + what + " have foreign mixins (" + String.join(", ", hits) + "), " + then);
            return true;
        }
        return false;
    }

    /** Quad emission: when hooked, every quad goes through vanilla's own putQuadData (culling and lighting stay fast). */
    private static final Map<String, Set<String>> EMIT = Map.of(
            "com.mojang.blaze3d.vertex.PoseStack", Set.of("translate", "pushPose", "popPose", "last"),
            "com.mojang.blaze3d.vertex.PoseStack$Pose", Set.of("transformNormal"),
            "net.minecraft.client.renderer.block.ModelBlockRenderer", Set.of("putQuadData"),
            "com.mojang.blaze3d.vertex.VertexConsumer", Set.of("putBulkData"),
            "com.mojang.blaze3d.vertex.BufferBuilder", Set.of("putBulkData", "addVertex", "beginVertex", "endLastVertex"),
            "com.mojang.blaze3d.vertex.ByteBufferBuilder", Set.of("reserve", "ensureCapacity"),
            "net.neoforged.neoforge.client.extensions.IVertexConsumerExtension", Set.of("putBulkData", "applyBakedLighting", "applyBakedNormals"),
            "net.minecraft.client.color.block.BlockColors", Set.of("getColor"));

    /** Fluids: when hooked, every fluid block goes through vanilla's own renderLiquid. */
    private static final Map<String, Set<String>> FLUID = Map.of(
            "net.minecraft.client.renderer.block.LiquidBlockRenderer", Set.of("*"),
            "net.minecraft.client.renderer.block.BlockRenderDispatcher", Set.of("renderLiquid"),
            "net.neoforged.neoforge.client.textures.FluidSpriteCache", Set.of("getFluidSprites"),
            "net.neoforged.neoforge.common.extensions.IBlockExtension", Set.of("shouldHideAdjacentFluidFace"),
            "net.neoforged.neoforge.common.extensions.IBlockStateExtension", Set.of("shouldHideAdjacentFluidFace"));

    static boolean emitHooked() {
        List<String> hits = find(EMIT);
        if (!hits.isEmpty()) {
            Log.info("Mesher: quad output has foreign mixins (" + String.join(", ", hits) + "), quads go through vanilla's putQuadData");
            return true;
        }
        return false;
    }

    static boolean fluidHooked() {
        List<String> hits = find(FLUID);
        if (!hits.isEmpty()) {
            Log.info("Mesher: fluid rendering has foreign mixins (" + String.join(", ", hits) + "), fluids go through vanilla's renderLiquid");
            return true;
        }
        return false;
    }

    /** Mixins into these make SimpleBakedModel no longer a pure function of the state: such models take the general path. */
    private static final Map<String, Set<String>> SIMPLE = Map.of(
            "net.minecraft.client.resources.model.SimpleBakedModel", Set.of("*"));

    /**
     * Foreign mixins that touch replaced methods but cannot change a section compile's output, by class name. Each
     * entry says why; anything not listed blocks the mesher.
     */
    private static final Map<String, String> NEUTRAL = Map.of(
            // Flywheel: tesselateBlock at getOffset calls prepareForModelLayer only when the consumer is its own
            // NeoforgeMeshEmitter (its model baking); section compiles write into BufferBuilders.
            "dev.engine_room.flywheel.impl.mixin.neoforge.ModelBlockRendererMixin", "acts on Flywheel's own consumer only",
            // ModernFix perf.chunk_meshing: replaces BlockPos.betweenClosed in compile with an iterator over the same
            // 4096 positions in another order (x, then z, then y); the mesher follows that order when it is applied.
            "org.embeddedt.modernfix.common.mixin.perf.chunk_meshing.RebuildTaskMixin", "block order followed (x, z, y)");

    static final String MODERNFIX_ORDER = "org.embeddedt.modernfix.common.mixin.perf.chunk_meshing.RebuildTaskMixin";

    /** True when ModernFix's chunk meshing mixin is applied to SectionCompiler: vanilla then meshes blocks y-major. */
    static boolean modernFixOrder() {
        try {
            ClassInfo info = ClassInfo.forName("net/minecraft/client/renderer/chunk/SectionCompiler");
            if (info != null) {
                for (IMixinInfo m : info.getAppliedMixins()) {
                    if (m.getClassName().equals(MODERNFIX_ORDER)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Null when nothing foreign touches what the mesher replaces, else the first finding. */
    static String check() {
        List<String> hits = find(REPLACED);
        if (!hits.isEmpty()) {
            return String.join(", ", hits);
        }
        return null;
    }

    private static final Map<String, Set<String>> LIGHT = Map.of(
            "net.minecraft.world.level.BlockAndTintGetter", Set.of("getBrightness"),
            "net.minecraft.client.renderer.chunk.RenderChunkRegion", Set.of("getBrightness", "getLightEngine"),
            "net.minecraft.world.level.lighting.LightEngine", Set.of("getLightValue", "getDataLayerData"),
            "net.minecraft.world.level.lighting.BlockLightSectionStorage", Set.of("getLightValue"),
            "net.minecraft.world.level.lighting.SkyLightSectionStorage", Set.of("getLightValue", "getDataLayer"),
            "net.minecraft.world.level.lighting.LayerLightSectionStorage", Set.of("getDataLayer", "getLightValue", "getStoredLevel"),
            "net.minecraft.world.level.lighting.DataLayerStorageMap", Set.of("getLayer"),
            "net.minecraft.world.level.lighting.LevelLightEngine", Set.of("getLayerListener"),
            "net.minecraft.world.level.chunk.DataLayer", Set.of("get"));

    static boolean lightReadsPure() {
        List<String> hits = find(LIGHT);
        if (!hits.isEmpty()) {
            Log.info("Mesher: the light engine's reads have foreign mixins (" + String.join(", ", hits) + "), light is asked position by position");
            return false;
        }
        return true;
    }

    private static final Map<String, Set<String>> MULTIPART = Map.of(
            "net.minecraft.client.resources.model.MultiPartBakedModel", Set.of("*"),
            "net.neoforged.neoforge.client.ChunkRenderTypeSet", Set.of("*"));

    static boolean multipartModelsPure() {
        List<String> hits = find(MULTIPART);
        if (!hits.isEmpty()) {
            Log.info("Mesher: MultiPartBakedModel has foreign mixins (" + String.join(", ", hits) + "), its models take the general path");
            return false;
        }
        return true;
    }

    private static final Map<String, Set<String>> WEIGHTED = Map.of(
            "net.minecraft.client.resources.model.WeightedBakedModel", Set.of("*"),
            "net.minecraft.util.random.WeightedRandom", Set.of("*"));

    static boolean weightedModelsPure() {
        List<String> hits = find(WEIGHTED);
        if (!hits.isEmpty()) {
            Log.info("Mesher: WeightedBakedModel has foreign mixins (" + String.join(", ", hits) + "), its models take the general path");
            return false;
        }
        return true;
    }

    static boolean simpleModelsPure() {
        List<String> hits = find(SIMPLE);
        if (!hits.isEmpty()) {
            Log.info("Mesher: SimpleBakedModel has foreign mixins (" + String.join(", ", hits) + "), its models take the general path");
            return false;
        }
        return true;
    }

    private static List<String> find(Map<String, Set<String>> targets) {
        List<String> hits = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : targets.entrySet()) {
            if (e.getKey().startsWith("net.neoforged.") && !ee.vance.antimatter.platform.Seam.MODEL_LIGHT) continue; // NeoForge's own classes
            for (IMixinInfo m : mixinsOf(e.getKey())) {
                String cls = m.getClassName();
                if (cls.startsWith("ee.vance.antimatter.") || NEUTRAL.containsKey(cls) || ee.vance.antimatter.platform.Seam.knownPatch(cls)) {
                    continue;
                }
                Set<String> touched = touched(cls);
                if (touched == null) {
                    hits.add(cls + " -> " + simple(e.getKey()) + " (unreadable)");
                    continue;
                }
                boolean all = e.getValue().contains("*");
                for (String t : touched) {
                    if (all || e.getValue().contains(t)) {
                        hits.add(cls + " -> " + simple(e.getKey()) + "." + t);
                        break;
                    }
                }
            }
        }
        return hits;
    }

    private static String simple(String n) {
        return n.substring(n.lastIndexOf('.') + 1);
    }

    /**
     * Methods of the target a mixin class can change: injector targets, overwrites, and every plain method it merges
     * (which may override an inherited one). Accessors, invokers, shadows and unique members do not count. Null when
     * the class cannot be read.
     */
    static Set<String> touched(String mixinClass) {
        Set<String> out = new HashSet<>();
        byte[] bytes;
        try (var in = MesherAudit.class.getClassLoader().getResourceAsStream(mixinClass.replace('.', '/') + ".class")) {
            if (in == null) {
                return null;
            }
            bytes = in.readAllBytes();
        } catch (Throwable t) {
            return null;
        }
        ClassNode cn = new ClassNode();
        new ClassReader(bytes).accept(cn, ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES);
        cn = ee.vance.antimatter.platform.Names.readable(mixinClass, cn);
        for (MethodNode mn : cn.methods) {
            List<AnnotationNode> anns = new ArrayList<>();
            if (mn.visibleAnnotations != null) {
                anns.addAll(mn.visibleAnnotations);
            }
            if (mn.invisibleAnnotations != null) {
                anns.addAll(mn.invisibleAnnotations);
            }
            boolean annotated = false;
            for (AnnotationNode an : anns) {
                if (an.desc.endsWith("/Overwrite;")) {
                    out.add(mn.name);
                    annotated = true;
                    continue;
                }
                if (an.desc.contains("/gen/Accessor;") || an.desc.contains("/gen/Invoker;") || an.desc.endsWith("/Shadow;") || an.desc.endsWith("/Unique;")) {
                    annotated = true;
                    continue;
                }
                if (an.desc.startsWith("Lorg/spongepowered/asm/mixin/injection/") || an.desc.startsWith("Lcom/llamalad7/mixinextras/")) {
                    annotated = true;
                }
                if (an.values == null) {
                    continue;
                }
                for (int i = 0; i + 1 < an.values.size(); i += 2) {
                    if ("method".equals(an.values.get(i))) {
                        Object v = an.values.get(i + 1);
                        if (v instanceof List<?> l) {
                            for (Object o : l) {
                                out.add(methodName(String.valueOf(o)));
                            }
                        } else {
                            out.add(methodName(String.valueOf(v)));
                        }
                    }
                }
            }
            boolean synthetic = (mn.access & org.objectweb.asm.Opcodes.ACC_SYNTHETIC) != 0 || mn.name.startsWith("lambda$");
            if (!annotated && !synthetic && !mn.name.equals("<init>") && !mn.name.equals("<clinit>")) {
                out.add(mn.name);
            }
        }
        return out;
    }

    private static String methodName(String selector) {
        String s = selector;
        int semi = s.indexOf(';');
        int paren = s.indexOf('(');
        if (s.startsWith("L") && semi > 0 && (paren < 0 || semi < paren)) {
            s = s.substring(semi + 1);
        }
        paren = s.indexOf('(');
        if (paren >= 0) {
            s = s.substring(0, paren);
        }
        int colon = s.indexOf(':');
        if (colon >= 0) {
            s = s.substring(0, colon);
        }
        return s;
    }

    @SuppressWarnings("unchecked")
    private static Set<IMixinInfo> mixinsOf(String className) {
        Set<IMixinInfo> out = new HashSet<>();
        try {
            ClassInfo info = ClassInfo.forName(className.replace('.', '/'));
            if (info == null) {
                return out;
            }
            out.addAll(info.getAppliedMixins());
            java.lang.reflect.Field f = ClassInfo.class.getDeclaredField("mixins");
            f.setAccessible(true);
            Object v = f.get(info);
            if (v instanceof Set<?> set) {
                for (Object o : set) {
                    if (o instanceof IMixinInfo mi) {
                        out.add(mi);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }
}

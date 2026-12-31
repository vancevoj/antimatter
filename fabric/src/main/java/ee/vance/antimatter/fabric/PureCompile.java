package ee.vance.antimatter.fabric;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.mesher.SectionCompilerAccess;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.service.MixinService;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Minecraft's section compiler as Mojang wrote it, next to the running one that other mods change: made at run time
 * from the player's own game file, only to compare Antimatter's chunks with. Never used to draw.
 */
public final class PureCompile implements Operation<SectionCompiler.Results> {
    private static final MethodHandle MAKE, COMPILE;

    static {
        MethodHandle make = null, compile = null;
        try {
            String name = SectionCompiler.class.getName().replace('.', '/'), copy = name + "$Antimatter";
            ClassNode raw = MixinService.getService().getBytecodeProvider().getClassNode(name, false);
            ClassWriter w = new ClassWriter(0);
            raw.accept(new ClassRemapper(w, new SimpleRemapper(name, copy)));
            var lookup = MethodHandles.privateLookupIn(SectionCompiler.class, MethodHandles.lookup());
            Class<?> c = lookup.defineClass(w.toByteArray());
            make = lookup.findConstructor(c, MethodType.methodType(void.class, BlockRenderDispatcher.class, BlockEntityRenderDispatcher.class)).asType(MethodType.methodType(Object.class, BlockRenderDispatcher.class, BlockEntityRenderDispatcher.class));
            for (var m : c.getDeclaredMethods()) {
                if (m.getReturnType() == SectionCompiler.Results.class && m.getParameterCount() == 4) {
                    m.setAccessible(true);
                    compile = lookup.unreflect(m).asType(MethodType.methodType(SectionCompiler.Results.class, Object.class, SectionPos.class, RenderChunkRegion.class, VertexSorting.class, SectionBufferBuilderPack.class));
                }
            }
            if (compile == null) throw new NoSuchMethodException("compile");
        } catch (Throwable t) {
            make = compile = null;
            Log.warn("Minecraft's own chunk building could not be set aside for comparing: " + t);
        }
        MAKE = make;
        COMPILE = compile;
    }

    private static volatile PureCompile last;
    private final SectionCompiler of;
    private final Object pure;

    private PureCompile(SectionCompiler of) throws Throwable {
        this.of = of;
        SectionCompilerAccess a = (SectionCompilerAccess) of;
        this.pure = MAKE.invoke(a.antimatter$blockRenderer(), a.antimatter$blockEntityRenderer());
    }

    public static Operation<SectionCompiler.Results> of(SectionCompiler c, Operation<SectionCompiler.Results> running) {
        if (COMPILE == null) return running;
        PureCompile p = last;
        if (p == null || p.of != c) {
            try {
                last = p = new PureCompile(c);
            } catch (Throwable t) {
                return running;
            }
        }
        return p;
    }

    @Override
    public SectionCompiler.Results call(Object... a) {
        try {
            return (SectionCompiler.Results) COMPILE.invoke(pure, (SectionPos) a[0], (RenderChunkRegion) a[1], (VertexSorting) a[2], (SectionBufferBuilderPack) a[3]);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }
}

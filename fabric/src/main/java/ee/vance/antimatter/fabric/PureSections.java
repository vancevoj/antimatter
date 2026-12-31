package ee.vance.antimatter.fabric;

import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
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
import java.util.function.Supplier;

/**
 * Minecraft's section compiler as Mojang wrote it, next to the running one that Fabric API and other mods change: made
 * from the player's own game file while it runs, only to compare the sections we build with. Never used to draw.
 */
public final class PureSections {
    private static final MethodHandle MAKE, COMPILE;
    private static final String[] PARTS = {"ambientOcclusion", "cutoutLeaves", "blockModelSet", "fluidModelSet", "blockColors"};
    private static final java.lang.reflect.Field[] FIELDS = new java.lang.reflect.Field[PARTS.length];

    static {
        MethodHandle make = null, compile = null;
        try {
            String name = SectionCompiler.class.getName().replace('.', '/'), copy = name + "$Antimatter";
            ClassNode raw = MixinService.getService().getBytecodeProvider().getClassNode(name, false);
            raw.nestMembers = null;
            raw.innerClasses.removeIf(i -> i.name.equals(copy));
            ClassWriter w = new ClassWriter(0);
            raw.accept(new ClassRemapper(w, new SimpleRemapper(org.objectweb.asm.Opcodes.ASM9, name, copy)));
            var lookup = MethodHandles.privateLookupIn(SectionCompiler.class, MethodHandles.lookup());
            Class<?> c = lookup.defineClass(w.toByteArray());
            var made = SectionCompiler.class.getDeclaredConstructors()[0].getParameterTypes();
            make = lookup.findConstructor(c, MethodType.methodType(void.class, made)).asType(MethodType.methodType(Object.class, made)).asSpreader(Object[].class, made.length);
            compile = lookup.findVirtual(c, "compile", MethodType.methodType(SectionCompiler.Results.class, SectionPos.class, RenderSectionRegion.class, VertexSorting.class, SectionBufferBuilderPack.class))
                    .asType(MethodType.methodType(SectionCompiler.Results.class, Object.class, SectionPos.class, RenderSectionRegion.class, VertexSorting.class, SectionBufferBuilderPack.class));
            for (int i = 0; i < PARTS.length; i++) (FIELDS[i] = SectionCompiler.class.getDeclaredField(PARTS[i])).setAccessible(true);
        } catch (Throwable t) {
            make = compile = null;
            Log.warn("Minecraft's own chunk building could not be set aside for comparing: " + t);
        }
        MAKE = make;
        COMPILE = compile;
    }

    private record Pure(SectionCompiler of, Object compiler) {
    }

    private static volatile Pure last;

    private PureSections() {
    }

    /** Builds the section Mojang's way; {@code running} (the changed one) when that is not possible. */
    public static Supplier<SectionCompiler.Results> of(SectionCompiler owner, SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, Supplier<SectionCompiler.Results> running) {
        if (COMPILE == null) return running;
        Pure p = last;
        if (p == null || p.of != owner) {
            try {
                Object[] parts = new Object[FIELDS.length];
                for (int i = 0; i < parts.length; i++) parts[i] = FIELDS[i].get(owner);
                last = p = new Pure(owner, (Object) MAKE.invoke(parts));
            } catch (Throwable t) {
                return running;
            }
        }
        Object compiler = p.compiler;
        return () -> {
            try {
                return (SectionCompiler.Results) COMPILE.invokeExact(compiler, at, region, sorting, buffers);
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable t) {
                throw new RuntimeException(t);
            }
        };
    }
}

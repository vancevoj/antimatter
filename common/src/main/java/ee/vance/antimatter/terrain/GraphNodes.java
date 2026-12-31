package ee.vance.antimatter.terrain;

import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Vanilla's section graph as a plain array (the graph's own section-to-node table: fixed size, entries set in place),
 * so a walk over it can be spread over several frames. Read through final method handles, looked up once; null
 * handles mean the layout is not the expected one and callers walk the graph the vanilla way.
 */
final class GraphNodes {
    private static final MethodHandle CURRENT;
    private static final MethodHandle STORAGE;
    private static final MethodHandle MAP;
    private static final MethodHandle NODES;
    private static final MethodHandle SECTION;

    static {
        MethodHandle cur = null, sto = null, map = null, nodes = null, sec = null;
        try {
            MethodHandles.Lookup l = MethodHandles.lookup();
            Class<?> state = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$GraphState");
            Class<?> storage = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$GraphStorage");
            Class<?> nodeMap = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$SectionToNodeMap");
            Class<?> node = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$Node");
            Field c = SectionOcclusionGraph.class.getDeclaredField("currentGraph");
            c.setAccessible(true);
            Method s = state.getDeclaredMethod("storage");
            s.setAccessible(true);
            Field m = storage.getDeclaredField("sectionToNodeMap");
            m.setAccessible(true);
            Field n = nodeMap.getDeclaredField("nodes");
            n.setAccessible(true);
            Field x = node.getDeclaredField("section");
            x.setAccessible(true);
            MethodType oo = MethodType.methodType(Object.class, Object.class);
            cur = l.unreflectGetter(c).asType(oo);
            sto = l.unreflect(s).asType(oo);
            map = l.unreflectGetter(m).asType(oo);
            nodes = l.unreflectGetter(n).asType(MethodType.methodType(Object[].class, Object.class));
            sec = l.unreflectGetter(x).asType(MethodType.methodType(RenderSection.class, Object.class));
        } catch (Throwable t) {
            cur = null;
        }
        CURRENT = cur;
        STORAGE = sto;
        MAP = map;
        NODES = nodes;
        SECTION = sec;
    }

    private GraphNodes() {
    }

    /** The current graph's node table (indexed by section, null where the graph did not reach), or null. */
    static Object[] of(SectionOcclusionGraph graph) {
        if (CURRENT == null) {
            return null;
        }
        try {
            Object state = ((AtomicReference<?>) (Object) CURRENT.invokeExact((Object) graph)).get();
            if (state == null) {
                return null;
            }
            return (Object[]) NODES.invokeExact((Object) MAP.invokeExact((Object) STORAGE.invokeExact(state)));
        } catch (Throwable t) {
            return null;
        }
    }

    static RenderSection section(Object node) {
        try {
            return (RenderSection) SECTION.invokeExact(node);
        } catch (Throwable t) {
            return null;
        }
    }
}

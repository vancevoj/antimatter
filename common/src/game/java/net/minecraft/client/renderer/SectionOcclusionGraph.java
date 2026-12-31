package net.minecraft.client.renderer;

import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Which sections the camera can reach. 1.20.1 keeps this inside its level renderer, which still does the walking; this
 * class of Antimatter's own holds the result and hands out the part in view, where later versions have it.
 */
public class SectionOcclusionGraph {
    private final AtomicReference<GraphStorage> currentGraph;

    public SectionOcclusionGraph(AtomicReference<GraphStorage> graph) { currentGraph = graph; }

    public void addSectionsInFrustum(Frustum frustum, List<RenderSection> out) {
        LinkedHashSet<Node> all = currentGraph.get().renderSections;
        for (Node n : all) if (frustum.isVisible(n.section.getBoundingBox())) out.add(n.section);
    }

    protected Node getNode(RenderSection s) { return currentGraph.get().sectionToNodeMap.get(s); }

    /** One reached section: the ways the walk came to it (sourceDirections) and went on the whole way (directions). */
    protected static class Node {
        protected final RenderSection section;
        private byte sourceDirections;
        byte directions;
        protected final int step;

        Node(RenderSection section, Direction from, int step) {
            this.section = section;
            this.step = step;
            if (from != null) addSourceDirection(from);
        }

        public void setDirections(byte before, Direction d) { directions |= before | bit(d.ordinal()); }

        public boolean hasDirection(Direction d) { return (directions & bit(d.ordinal())) != 0; }

        public void addSourceDirection(Direction d) { sourceDirections |= bit(d.ordinal()); }

        public boolean hasSourceDirection(int d) { return (sourceDirections & bit(d)) != 0; }

        public boolean hasSourceDirections() { return sourceDirections != 0; }

        private static byte bit(int d) { return (byte) (1 << d); }

        @Override public int hashCode() { return section.getOrigin().hashCode(); }

        @Override public boolean equals(Object o) {
            if (!(o instanceof Node n)) return false;
            BlockPos mine = section.getOrigin();
            return mine.equals(n.section.getOrigin());
        }
    }

    /** The walk's order twice: as the set the game asks, and as a list that can be read from any place. */
    public static final class Nodes extends LinkedHashSet<Node> {
        public final java.util.ArrayList<Node> order;

        Nodes(int room) {
            super(room);
            order = new java.util.ArrayList<>(room);
        }

        @Override public boolean add(Node n) { return super.add(n) && order.add(n); }
    }

    public static class GraphStorage {
        public final SectionToNodeMap sectionToNodeMap;
        public final LinkedHashSet<Node> renderSections;

        public GraphStorage(int sections) {
            sectionToNodeMap = new SectionToNodeMap(sections);
            renderSections = new Nodes(sections);
        }
    }

    static class SectionToNodeMap {
        private final Node[] nodes;

        SectionToNodeMap(int sections) { nodes = new Node[sections]; }

        public void put(RenderSection s, Node n) { nodes[s.index] = n; }

        public Node get(RenderSection s) { return s.index >= 0 && s.index < nodes.length ? nodes[s.index] : null; }
    }
}

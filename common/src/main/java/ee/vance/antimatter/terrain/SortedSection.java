package ee.vance.antimatter.terrain;

/** Duck interface on vanilla's RenderSection (mixin terrain.RenderSectionSortMixin): the newest translucent order sorted for it. */
public interface SortedSection {
    /** Newest order any worker sorted for this section (compile or resort), null = none yet. */
    SortMemo antimatter$lastSort();

    void antimatter$lastSort(SortMemo m);
}

package ee.vance.antimatter.mesher;

/** Implemented by every block state (mixin): one slot for the mesher's per-state facts, so a lookup is a field read. */
public interface InfoHolder {
    Object antimatter$meshInfo();

    void antimatter$meshInfo(Object info);
}

package ee.vance.antimatter.replay;

/** Added to every BlockEntity by a mixin: the ledger entry, without a map lookup per frame. */
public interface ReplayHolder {
    Object antimatter$replay();

    void antimatter$replay(Object entry);
}

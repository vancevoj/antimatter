package ee.vance.antimatter.boot;

import java.util.ArrayList;
import java.util.List;

/** Text for /antimatter boot. */
public final class BootReport {
    private BootReport() {
    }

    public static List<String> lines(boolean reloads) {
        List<String> out = new ArrayList<>(Deferred.report());
        out.addAll(JoinGate.report());
        out.addAll(NeedTime.report());
        out.addAll(SetupInventory.report());
        out.addAll(SetupLock.report());
        out.addAll(ee.vance.antimatter.join.JoinReport.lines());
        out.addAll(InstantHome.report());
        out.addAll(ee.vance.antimatter.boot.cache.CoreBoot.report());
        out.addAll(BootClock.report());
        if (reloads) {
            for (ReloadTrace t : ReloadTrace.recent()) {
                out.addAll(t.table(12));
            }
        } else {
            List<ReloadTrace> r = ReloadTrace.recent();
            if (!r.isEmpty()) {
                out.add(r.get(r.size() - 1).table(0).get(0));
            }
            out.add("/antimatter boot reloads: per listener tables");
        }
        return out;
    }
}

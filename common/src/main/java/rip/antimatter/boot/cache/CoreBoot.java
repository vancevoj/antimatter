package rip.antimatter.boot.cache;

import rip.antimatter.early.MixinPatch;

import java.util.ArrayList;
import java.util.List;

/** The core loading mechanics' lines for /antimatter boot. */
public final class CoreBoot {
    private CoreBoot() {
    }

    public static List<String> report() {
        List<String> out = new ArrayList<>();
        TransformFront f = TransformFront.get();
        if (f != null) {
            out.addAll(f.report());
        } else {
            out.add("Parallel class loading: not installed");
        }
        try {
            var os = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            out.add(String.format("Process CPU so far: %.1f s at %.2f s since launch (%d cores seen)", os.getProcessCpuTime() / 1e9,
                    rip.antimatter.boot.BootClock.now(), Runtime.getRuntime().availableProcessors()));
        } catch (Throwable ignored) {
            // not a HotSpot JVM
        }
        out.addAll(rip.antimatter.boot.ModOrderProbe.report());
        out.add(rip.antimatter.boot.MenuFrames.line());
        out.add(rip.antimatter.boot.ShapeMemo.report());
        out.add(rip.antimatter.boot.stage.ShapeOnce.report());
        out.add(rip.antimatter.boot.StitchFast.report());
        out.add(rip.antimatter.boot.stage.AtlasCache.report());
        out.add(rip.antimatter.boot.stage.ResolveOnce.report());
        out.add(Prefetch.report());
        out.add(rip.antimatter.early.GcBoost.status());
        out.add(rip.antimatter.early.G1Room.status());
        List<String> mp = MixinPatch.status();
        out.add("Mixin patch: " + (mp.isEmpty() ? "not run (early part absent)" : String.join("; ", mp))
                + (MixinPatchCheck.result.isEmpty() ? "" : "; " + MixinPatchCheck.result));
        return out;
    }
}

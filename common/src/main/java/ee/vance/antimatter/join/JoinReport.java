package ee.vance.antimatter.join;

import java.util.ArrayList;
import java.util.List;

/** Join track lines for /antimatter boot. */
public final class JoinReport {
    private JoinReport() {
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add(JoinExit.report());
        out.add(JoinFirstView.report());
        out.add(TemplateCache.report());
        return out;
    }
}

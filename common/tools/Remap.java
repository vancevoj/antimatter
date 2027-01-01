import net.fabricmc.tinyremapper.*;
import net.fabricmc.tinyremapper.extension.mixin.MixinExtension;

import java.nio.file.*;

/** Build tool: Remap NAMES.tiny FROM TO IN.jar OUT.jar classpath... : translates finished classes (patches included) between obf, srg and mcp. */
public final class Remap {
    public static void main(String[] a) throws Exception {
        TinyRemapper r = TinyRemapper.newRemapper().withMappings(TinyUtils.createTinyMappingProvider(Paths.get(a[0]), a[1], a[2])).ignoreConflicts(true).extension(new MixinExtension()).build();
        try (OutputConsumerPath out = new OutputConsumerPath.Builder(Paths.get(a[4])).build()) {
            out.addNonClassFiles(Paths.get(a[3]));
            for (int i = 5; i < a.length; i++) r.readClassPath(Paths.get(a[i]));
            r.readInputs(Paths.get(a[3]));
            r.apply(out);
        } finally {
            r.finish();
        }
    }
}

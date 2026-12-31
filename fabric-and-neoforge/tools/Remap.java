import net.fabricmc.tinyremapper.*;
import net.fabricmc.tinyremapper.extension.mixin.MixinExtension;

import java.nio.file.*;

/** Build tool: Remap NAMES.tiny IN.jar OUT.jar classpath... : Mojang's names to the ones the loader's game runs with. */
public final class Remap {
    public static void main(String[] a) throws Exception {
        boolean back = a[0].equals("--back"); // from the loader's names to ours, for a game the loader has changed
        if (back) a = java.util.Arrays.copyOfRange(a, 1, a.length);
        TinyRemapper r = TinyRemapper.newRemapper().withMappings(TinyUtils.createTinyMappingProvider(Path.of(a[0]), back ? "intermediary" : "named", back ? "named" : "intermediary")).ignoreConflicts(true).extension(new MixinExtension()).build();
        try (OutputConsumerPath out = new OutputConsumerPath.Builder(Path.of(a[2])).build()) {
            for (int i = 3; i < a.length; i++) r.readClassPath(Path.of(a[i]));
            r.readInputs(Path.of(a[1]));
            r.apply(out);
        } finally {
            r.finish();
        }
    }
}

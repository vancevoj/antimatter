package ee.vance.antimatter.memory;

import com.mojang.datafixers.DSL;
import com.mojang.datafixers.DataFixer;
import com.mojang.datafixers.DataFixerBuilder;
import com.mojang.datafixers.schemas.Schema;
import com.mojang.serialization.Dynamic;
import ee.vance.antimatter.core.Log;
import net.minecraft.SharedConstants;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.filefix.FileFixException;
import net.minecraft.util.filefix.FileFixerUpper;
import net.minecraft.util.worldupdate.UpgradeProgress;
import net.minecraft.world.level.storage.LevelStorageSource;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * The game's converters for data of older Minecraft versions, made when the first piece of old data is read.
 *
 * <p>Minecraft builds all of them at every start (a type for everything that was ever saved, in some 300 versions) and
 * holds them for the whole session, also when every world on the computer is up to date. Data of the current version
 * passes through unchanged, which needs none of them. The converters themselves are the game's own, made by its own code.
 */
public final class Fixers {
    private record Real(DataFixer data, FileFixerUpper files) {
    }

    private static volatile Real real;
    private static volatile double seconds;

    private static final DataFixer DATA = new DataFixer() {
        @Override
        public <T> Dynamic<T> update(DSL.TypeReference type, Dynamic<T> input, int version, int newVersion) {
            return version >= newVersion ? input : real().data.update(type, input, version, newVersion);
        }

        @Override
        public Schema getSchema(int key) {
            return real().data.getSchema(key);
        }
    };

    /** Hands out the converters above, so the game's own code that asks this for them stays as it is. */
    private static final class Later extends DataFixerBuilder.Result {
        Later(DataFixerBuilder b) {
            b.super(null);
        }

        @Override
        public DataFixer fixer() {
            return DATA;
        }

        @Override
        public CompletableFuture<?> optimize(Set<DSL.TypeReference> types, Executor executor) {
            return CompletableFuture.completedFuture(null);
        }
    }

    private static final FileFixerUpper FILES = new FileFixerUpper(new Later(new DataFixerBuilder(0)), List.of(), 0) {
        @Override
        public boolean requiresFileFixing(int version) {
            return version < now() && real().files.requiresFileFixing(version);
        }

        @Override
        public Dynamic<?> fix(LevelStorageSource.LevelStorageAccess world, Dynamic<?> tag, UpgradeProgress progress, int to) throws FileFixException {
            return requiresFileFixing(net.minecraft.nbt.NbtUtils.getDataVersion(tag)) ? real().files.fix(world, tag, progress, to) : super.fix(world, tag, progress, to);
        }
    };

    private Fixers() {
    }

    private static int now() {
        return SharedConstants.getCurrentVersion().dataVersion().version();
    }

    public static DataFixer data() {
        return DATA;
    }

    public static FileFixerUpper files() {
        return FILES;
    }

    public static boolean made() {
        return real != null;
    }

    private static Real real() {
        Real r = real;
        if (r != null) return r;
        synchronized (Fixers.class) {
            if (real == null) {
                long t = System.nanoTime();
                DataFixerBuilder data = new DataFixerBuilder(now());
                FileFixerUpper.Builder files = new FileFixerUpper.Builder(now());
                DataFixers.addFixers(data, files);
                DataFixerBuilder.Result made = data.build();
                real = new Real(made.fixer(), files.build(made));
                seconds = (System.nanoTime() - t) / 1e9;
                Log.info(String.format(Locale.ROOT, "Something from an older Minecraft version was read: converters made in %.2f s", seconds));
            }
            return real;
        }
    }
}

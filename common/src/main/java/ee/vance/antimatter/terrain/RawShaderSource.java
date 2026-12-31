package ee.vance.antimatter.terrain;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Programs whose source is final GLSL: a terrain variant built from the source the driver compiled for vanilla's
 * program, after every preprocessor ran. ProgramRawSourceMixin hands such a source to the driver without running the
 * preprocessor again, so a mod hook on {@code GlslPreprocessor.process} that is not idempotent (Polytone inserts its
 * colored light include into every terrain shader) does not add its code a second time.
 */
public final class RawShaderSource {
    private static final Set<String> NAMES = ConcurrentHashMap.newKeySet();

    private RawShaderSource() {
    }

    static void begin(String programName) {
        NAMES.add(programName);
    }

    static void end(String programName) {
        NAMES.remove(programName);
    }

    /** True while the program of this name compiles from a source that every preprocessor already processed. */
    public static boolean active(String programName) {
        return !NAMES.isEmpty() && NAMES.contains(programName);
    }
}

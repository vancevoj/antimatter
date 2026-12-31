package ee.vance.antimatter.plain;

/**
 * Recognize the older vanilla terrain shaders with the common signature test. Keep the original fog calculation
 * in the shader sent to the GPU. Even a pure camera rotation can change the length by a rounding step. A matched
 * pair can omit its unused normal varying. Leave unrecognized shaders intact.
 */
public final class StockShaders {
    private static final String[][] FOG = {
            {"float fog_distance(mat4 modelViewMat, vec3 pos, int shape) {", "float fog_distance(vec3 pos, int shape) {"},
            {"        return length((modelViewMat * vec4(pos, 1.0)).xyz);\n", "        return length(pos);\n"},
            {"        float distXZ = length((modelViewMat * vec4(pos.x, 0.0, pos.z, 1.0)).xyz);\n        float distY = length((modelViewMat * vec4(0.0, pos.y, 0.0, 1.0)).xyz);\n",
                    "        float distXZ = length(pos.xz);\n        float distY = abs(pos.y);\n"}};
    private static final String[][] VERTEX = {
            {"    lightDir0 = normalize(lightDir0);\n    lightDir1 = normalize(lightDir1);\n", ""},
            {"    vertexDistance = fog_distance(ModelViewMat, pos, FogShape);\n", "    vertexDistance = fog_distance(pos, FogShape);\n"}};
    private static final String[][] UNUSED = {
            {"out vec4 normal;\n", ""},
            {"    normal = ProjMat * ModelViewMat * vec4(Normal, 0.0);\n", ""}};
    private static final String[][] FRAGMENT = {{"in vec4 normal;\n", ""}};

    private StockShaders() {
    }

    /** Every piece has to be there exactly once, else null. */
    private static String say(String text, String[][]... pieces) {
        for (String[][] list : pieces) for (String[] p : list) {
            int at = text.indexOf(p[0]);
            if (at < 0 || text.indexOf(p[0], at + 1) >= 0) return null;
            text = text.substring(0, at) + p[1] + text.substring(at + p[0].length());
        }
        return text;
    }

    /** Compare the signatures and draw with the original math in vertex and fragment. */
    public record Sources(String vertex, String fragment, String vertexSignature, String fragmentSignature) {}

    public static Sources match(String vertex, String fragment, java.util.function.Predicate<String> known) {
        Sources same = new Sources(vertex, fragment, vertex, fragment);
        if (vertex == null || fragment == null) return same;
        String v = say(vertex, UNUSED), f = say(fragment, FRAGMENT);
        if (v == null || f == null || f.contains("normal")) return same;
        String signature = say(v, FOG, VERTEX);
        String normalized = say(f, FOG);
        return signature == null || normalized == null || !known.test(signature)
                ? same : new Sources(v, f, signature, normalized);
    }
}

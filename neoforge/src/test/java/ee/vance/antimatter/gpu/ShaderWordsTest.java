package ee.vance.antimatter.gpu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Words GLSL keeps for itself. Some compilers take them as names all the same, others (NVIDIA, OpenGL) refuse the whole shader. */
class ShaderWordsTest {
    private static final String KEPT = "packed|common|partition|active|asm|class|union|enum|typedef|template|this|resource|goto|inline|noinline|public|static|extern|external|interface|long|short|"
            + "half|fixed|unsigned|superp|input|output|filter|sizeof|cast|namespace|using|hvec[234]|fvec[234]|sampler3DRect|sample|subroutine|patch";
    private static final Pattern NAMED = Pattern.compile("\\b(?:void|float|int|uint|bool|[iub]?vec[234]|mat[234])\\s+(" + KEPT + ")\\b");

    @Test
    void noShaderUsesAWordOfTheLanguageAsAName() throws IOException {
        List<String> found = new ArrayList<>();
        int files = 0;
        try (Stream<Path> all = Files.walk(Path.of("src/main/resources/assets/antimatter/shaders"))) {
            for (Path p : (Iterable<Path>) all.filter(f -> f.toString().matches(".*\\.(vsh|fsh|glsl|vert|frag|comp)"))::iterator) {
                files++;
                Matcher m = NAMED.matcher(Files.readString(p).replaceAll("//[^\n]*", ""));
                while (m.find()) found.add(p.getFileName() + ": " + m.group(1));
            }
        }
        assertTrue(files > 10, "shaders found: " + files);
        assertEquals(List.of(), found);
    }
}

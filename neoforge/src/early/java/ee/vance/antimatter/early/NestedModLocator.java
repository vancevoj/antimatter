package ee.vance.antimatter.early;

import cpw.mods.jarhandling.JarContents;
import cpw.mods.niofs.union.UnionFileSystem;
import net.neoforged.neoforgespi.ILaunchContext;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFileCandidateLocator;
import net.neoforged.neoforgespi.locating.IncompatibleFileReporting;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;

import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.Optional;

/**
 * In the release jar the early part is the outer jar (FML loads it into its service layer, so it is not a mod itself)
 * and the mod is nested at {@link #NESTED}. This hands the nested jar to FML exactly like a jar-in-jar dependency.
 * In development the early jar has no nested mod and this does nothing.
 */
public final class NestedModLocator implements IModFileCandidateLocator {
    static final String NESTED = "META-INF/jarjar/antimatter-mod.jar";

    @Override
    public void findCandidates(ILaunchContext context, IDiscoveryPipeline pipeline) {
        Path outer = ownJar();
        if (outer == null || !Files.isRegularFile(outer)) {
            return;
        }
        try {
            // Same route as FML's own jar-in-jar locator: a union file system path to the nested jar, then a jij file
            // system over it (the jij provider needs a hierarchical URI, which a plain zip path does not give).
            JarContents outerContents = JarContents.of(outer);
            Optional<URI> inner = outerContents.findFile(NESTED);
            if (inner.isEmpty()) {
                return;
            }
            Path nested = Paths.get(inner.get());
            URI uri = new URI("jij:" + nested.toAbsolutePath().toUri().getRawSchemeSpecificPart()).normalize();
            FileSystem jij = FileSystems.newFileSystem(uri, Map.of("packagePath", nested));
            JarContents contents = JarContents.of(jij.getPath("/"));
            pipeline.addJarContent(contents, ModFileDiscoveryAttributes.DEFAULT, IncompatibleFileReporting.ERROR);
        } catch (Throwable t) {
            Instant.log("could not open the nested mod jar in " + outer + ": " + t);
        }
    }

    /** The jar this early part was loaded from (the release jar in mods/), or null in development. */
    static Path ownJar() {
        try {
            Module m = NestedModLocator.class.getModule();
            if (m.getLayer() == null) {
                return null;
            }
            Optional<URI> loc = m.getLayer().configuration().findModule(m.getName()).flatMap(r -> r.reference().location());
            if (loc.isEmpty()) {
                return null;
            }
            Path p = Paths.get(loc.get());
            if (p.getFileSystem() instanceof UnionFileSystem u) {
                p = u.getPrimaryPath();
            }
            return p;
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public String toString() {
        return "antimatter nested mod";
    }
}

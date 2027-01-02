package rip.antimatter.bench;

import rip.antimatter.core.Log;
import rip.antimatter.early.GlowBench;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;

/** The result as a picture to share: all tests, the computer, and whose benchmark it is. Drawn in memory, not taken from the screen. */
public final class Shot {
    private static final int SCALE = 3;

    private Shot() {
    }

    static byte[] png(Minecraft mc, Result r) throws IOException {
        Picture.Image font, logo;
        try (java.io.InputStream in = Shot.class.getResourceAsStream("/assets/minecraft/textures/font/ascii.png")) {
            font = Picture.Image.read(in);
        }
        try (java.io.InputStream in = Shot.class.getResourceAsStream("/antimatter-logo.png")) {
            logo = in == null ? null : Picture.Image.read(in);
        }
        return draw(font, logo, r);
    }

    static byte[] draw(Picture.Image font, Picture.Image logo, Result r) {
        Picture c = new Picture(GlowBench.CARD * SCALE, GlowBench.cardHeight(r.rows.size(), r.facts.size()) * SCALE, SCALE, font);
        float y = GlowBench.card(c, "Benchmark", r.line, r.rows, r.facts, "Free on antimatter.rip", "Performance mod for Minecraft");
        if (logo != null) c.image(logo, 24, y, GlowBench.LOGO);
        return c.png();
    }

    /** What to tell the player: on the clipboard, or saved because the clipboard did not take it. */
    public static CompletableFuture<String> copy(Result r) {
        Minecraft mc = Minecraft.getMinecraft();
        return CompletableFuture.supplyAsync(() -> {
            try {
                byte[] png = png(mc, r);
                if (clipboard(mc, png)) return "The picture is on your clipboard.";
                store(mc, png);
                return "The clipboard did not take the picture, so it is in your screenshots folder.";
            } catch (IOException | RuntimeException | LinkageError e) {
                return failed(e);
            }
        });
    }

    /** Not on the render thread. */
    private static boolean clipboard(Minecraft mc, byte[] png) {
        try {
            java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(new ByteArrayInputStream(png));
            if (image == null || java.awt.GraphicsEnvironment.isHeadless()) return false;
            java.awt.datatransfer.DataFlavor picture = java.awt.datatransfer.DataFlavor.imageFlavor;
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.Transferable() {
                @Override public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
                    return new java.awt.datatransfer.DataFlavor[]{picture};
                }
                @Override public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor flavor) {
                    return picture.equals(flavor);
                }
                @Override public Object getTransferData(java.awt.datatransfer.DataFlavor flavor)
                        throws java.awt.datatransfer.UnsupportedFlavorException {
                    if (!isDataFlavorSupported(flavor)) throw new java.awt.datatransfer.UnsupportedFlavorException(flavor);
                    return image;
                }
            }, null);
            return true;
        } catch (Exception | LinkageError problem) { return false; }
    }

    public static CompletableFuture<String> save(Result r) {
        Minecraft mc = Minecraft.getMinecraft();
        return CompletableFuture.supplyAsync(() -> {
            try {
                store(mc, png(mc, r));
                return "The picture is in your screenshots folder.";
            } catch (IOException | RuntimeException | LinkageError e) {
                return failed(e);
            }
        });
    }

    private static String failed(Throwable e) {
        Log.warn("The picture of the benchmark could not be made (" + e + ")");
        return "The picture could not be made, details are in the log.";
    }

    private static void store(Minecraft mc, byte[] png) throws IOException {
        Path folder = Files.createDirectories(mc.mcDataDir.toPath().resolve("screenshots"));
        String name = "antimatter-benchmark-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss", Locale.ROOT)) + ".png";
        Files.write(folder.resolve(name), png);
    }

    /** The report as a file, for whoever wants to read it before it is sent. */
    public static Path report(Result r) throws IOException {
        Path f = Files.createDirectories(Minecraft.getMinecraft().mcDataDir.toPath().resolve(".antimatter").resolve("benchmark")).resolve("report.json");
        return Files.write(f, r.report().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}

package rip.antimatter.early;

import rip.antimatter.core.Log;
import org.lwjgl.opengl.*;

/** The display is the game's own. Release its context before the game initializes rendering. */
final class InstantWindow implements Runnable {
    private final int width, height;

    private final boolean fullscreen;

    InstantWindow(int width, int height, boolean full) {
        int w = 0, h = 0;
        java.nio.file.Path options = Instant.gameDir().resolve("options.txt");
        if (java.nio.file.Files.isRegularFile(options)) {
            try (java.io.BufferedReader in = java.nio.file.Files.newBufferedReader(options)) {
                for (String line; (line = in.readLine()) != null;) {
                    if (line.startsWith("overrideWidth:")) w = Integer.parseInt(line.substring(14));
                    else if (line.startsWith("overrideHeight:")) h = Integer.parseInt(line.substring(15));
                    else if (line.equals("fullscreen:true")) full = true;
                }
            } catch (java.io.IOException | NumberFormatException ignored) {
                // Let the game's options reader handle invalid values.
            }
        }
        this.width = w > 0 && h > 0 ? w : width;
        this.height = w > 0 && h > 0 ? h : height;
        this.fullscreen = full;
    }

    @Override public void run() { open(false); }

    void open(boolean owner) {
        boolean created = false;
        try {
            if (Instant.stopped() || Display.isCreated()) return;
            if (fullscreen) Display.setDisplayModeAndFullscreen(Display.getDesktopDisplayMode());
            else Display.setDisplayMode(new DisplayMode(Math.max(320, width), Math.max(240, height)));
            Display.setTitle("Minecraft 1.7.10");
            Display.setResizable(true);
            PixelFormat format = new PixelFormat().withDepthBits(24);
            if (Instant.forge() && Boolean.getBoolean("forge.forceDisplayStencil")) format = format.withStencilBits(8);
            GraphicsContext.create(format);
            created = true;
            Instant.opened();
            if (owner) {
                Instant.picture(true);
                Display.update();
                Instant.keepOwner();
                return;
            }
            while (!Instant.stopped()) {
                Instant.picture(true);
                Display.update();
                Display.sync(60);
            }
        } catch (Throwable e) {
            Log.warn("Early display unavailable. Continuing with the game window: " + e);
            if (created) Display.destroy();
            created = false;
            Instant.failed();
        } finally {
            if (created && !owner) {
                try { Display.releaseContext(); }
                catch (Exception failed) {
                    Display.destroy();
                    Instant.failed();
                }
            }
        }
    }
}

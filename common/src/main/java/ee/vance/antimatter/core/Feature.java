package ee.vance.antimatter.core;

/**
 * Every part of Antimatter that can be switched. {@code group} is the package under {@code ee.vance.antimatter.mixin} with its patches:
 * when every feature of a group is off, those patches are not applied at all. {@link Guard} can also switch a feature off while playing.
 */
public enum Feature {
    GL("gl.state", "gl", true, "Keeps OpenGL state and matrices on the CPU and sends only what a draw really needs."),
    BATCH("render.batch", "gl", true, "Draws models, items, text and other small pieces together instead of one by one."),
    MODELS("entity.models", "models", true, "Builds the shapes of mobs, chests and other models on the CPU, so many of them fit in one draw."),
    TEXT("text.layout", "text", true, "Finds letters in the font at once and keeps the lines of signs instead of laying them out in every frame."),
    TERRAIN("terrain.regions", "terrain", true, "Keeps the land in a few large buffers to reduce memory use and buffer changes."),
    WALK("terrain.occlusion", "terrain", true, "Finds the visible parts of the land with a faster search that leaves no garbage."),
    FACES("terrain.faceSkip", "terrain", true, "Skips the sides of the land that face away from you."),
    UPLOADS("chunks.uploadBudget", "terrain", true, "Spreads the upload of new land over several frames."),
    BUILDERS("terrain.builders", "builders", true, "Builds new land on background threads that leave the game thread its core."),
    NEARBY("terrain.nearby", "terrain", true, "Changes near you that you did not make yourself are built in the background instead of holding up the frame."),
    MESHER("terrain.mesher", "mesher", true, "Builds the land with a faster method that gives exactly the game's result."),
    SORT("terrain.sortSkip", "sort", true, "Sorts the faces of water and glass with less work."),
    ENTITY_CULL("render.entityCull", "entitycull", true, "Leaves out chests, signs and other block entities that are not in view."),
    PARTICLES("particles.fast", "particles", true, "Skips particles out of view and looks up their light once per block."),
    CLOUDS("render.clouds", "clouds", true, "Shares one cloud buffer between the two drawing passes."),
    ANIMATIONS("render.animTex", "animtex", true, "Sends moving textures such as water and fire to the graphics card only while they are in view."),
    DIRECT("frame.direct", "window", true, "Draws straight into the window instead of into a picture that is copied there afterwards."),
    PACING("pacing.metronome", "loop", true, "Keeps a frame limit evenly spaced and takes away needless waiting."),
    GARBAGE("frame.lessGarbage", "garbage", true, "The renderer shares short lists it only reads instead of copying them every time."),
    SETTINGS("ui.settings", "settings", true, "Video Settings with pages, a search and Antimatter's features."),
    ERRORS("frame.sync", "loop", true, "Leaves out checks that make the CPU wait for the graphics card.");

    public final String id, group, text;
    public final boolean normally;
    volatile boolean on;
    private boolean available = true;

    // The installer and the game must agree about the patch groups before any GUI class loads.
    static {
        try (java.io.InputStream in = Feature.class.getResourceAsStream("unavailable.txt")) {
            if (in != null) {
                java.io.BufferedReader rows = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"));
                for (String line; (line = rows.readLine()) != null; ) {
                    if (line.trim().isEmpty()) continue;
                    Feature f = byId(line.trim());
                    if (f == null) throw new IllegalArgumentException("Unknown feature " + line);
                    f.available = f.on = false;
                }
            }
        } catch (java.io.IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public boolean available() { return available; }

    Feature(String id, String group, boolean normally, String text) {
        this.id = id;
        this.group = group;
        this.normally = normally;
        this.text = text;
        this.on = normally;
    }

    public boolean on() {
        return on;
    }

    /** Whether any feature of a patch package is on. A package nobody claims is always needed. */
    public static boolean group(String group) {
        boolean known = false;
        for (Feature f : values()) if (f.group.equals(group)) {
            known = true;
            if (f.on) return true;
        }
        return !known;
    }

    public static Feature byId(String id) {
        for (Feature f : values()) if (f.id.equals(id)) return f;
        return null;
    }
}

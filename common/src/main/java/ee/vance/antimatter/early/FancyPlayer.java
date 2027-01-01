package ee.vance.antimatter.early;

import org.joml.Matrix4f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * FancyMenu's player model element ({@code fancymenu_customization_player_entity}) drawn early, following the mouse
 * every frame. The pose rule was measured from the real element's draws at 56 mouse places (the large test modpack, scale 41; lab
 * pose capture, every vertex fitted to 1e-5) and checked against a live title frame (all 288 vertices: GUI position
 * within 0.0001 px, depth within 0.001, normals and texture coordinates equal): the vanilla inventory entity pose, scale x 0.9375, head and body turning by
 * 20 x atan(distance / 40) degrees towards the cursor, the element's size 0.6 x 1.8 times its scale, parallax shifting
 * the model by (int) of a tenth of its intensity times the cursor's distance from the screen centre, the arms' idle sway
 * frozen at age 1, the name tag 2.3 blocks up, see-through and then plain. The skin is the one the real element drew,
 * learned at a check and kept per player.
 */
final class FancyPlayer {
    /** A learned skin: 64 x 64 RGBA and the arm model. */
    record Skin(byte[] rgba, boolean slim, float[] light0, float[] light1) {
    }

    final float scale;
    final boolean showName;
    final String name;
    final Skin skin;
    final float parallaxX, parallaxY;
    final float[] rightArm, leftArm, rightLeg, leftLeg;

    private FancyPlayer(FancyLayout.Block b, Skin skin, String name) {
        this.scale = (float) b.d("scale", 30);
        this.showName = b.b("showname", true);
        this.name = name;
        this.skin = skin;
        boolean par = b.b("enable_parallax", false);
        float sign = b.b("invert_parallax", false) ? -1 : 1;
        this.parallaxX = par ? sign * (float) b.d("parallax_intensity_x", 0.5) : 0;
        this.parallaxY = par ? sign * (float) b.d("parallax_intensity_y", 0.5) : 0;
        this.rightArm = deg(b, "right_arm");
        this.leftArm = deg(b, "left_arm");
        this.rightLeg = deg(b, "right_leg");
        this.leftLeg = deg(b, "left_leg");
    }

    private static float[] deg(FancyLayout.Block b, String part) {
        return new float[]{(float) Math.toRadians(b.d(part + "_x_rot", 0)), (float) Math.toRadians(b.d(part + "_y_rot", 0)),
                (float) Math.toRadians(b.d(part + "_z_rot", 0))};
    }

    /** Why this element cannot be drawn early, or null. */
    static String unsupported(FancyLayout.Block b, Skin skin) {
        if (!b.b("copy_client_player", false)) {
            return "player model of another player";
        }
        if (!b.b("head_follows_mouse", false) || !b.b("body_follows_mouse", false)) {
            return "player model with a fixed pose";
        }
        if (b.b("parrot", false) || b.b("is_baby", false) || b.b("crouching", false)) {
            return "player model with a parrot, baby size or crouching";
        }
        for (String k : new String[]{"body_x_rot_advanced_mode", "head_x_rot_advanced_mode", "head_y_rot_advanced_mode", "left_arm_z_rot_advanced_mode",
                "right_arm_z_rot_advanced_mode", "left_leg_x_rot_advanced_mode", "right_leg_x_rot_advanced_mode"}) {
            if (b.b(k, false)) {
                return "player model with computed rotations";
            }
        }
        if (skin == null) {
            return "player model whose skin is not learned yet (it is at the first check)";
        }
        return null;
    }

    /** True when the element draws nothing visible (the large test modpack's second model at scale 0.0001). */
    static boolean invisible(FancyLayout.Block b) {
        return b.d("scale", 30) < 0.05;
    }

    static FancyPlayer of(FancyLayout.Block b, Skin skin, String name) {
        return unsupported(b, skin) != null ? null : new FancyPlayer(b, skin, name);
    }

    // ---------------------------------------------------------------- skin cache

    static Path skinFile(Path dir, String elementId, String ext) {
        return dir.resolve("fancy-skin-" + elementId.replaceAll("[^A-Za-z0-9_-]", "_") + ext);
    }

    /** The skin the real element drew for this player, or null. */
    static Skin readSkin(Path dir, String elementId, String uuid) {
        try {
            Path txt = skinFile(dir, elementId, ".txt"), raw = skinFile(dir, elementId, ".rgba");
            if (!Files.isRegularFile(txt) || !Files.isRegularFile(raw)) {
                return null;
            }
            String[] kv = Files.readString(txt, StandardCharsets.UTF_8).trim().split("\\s+");
            if (kv.length < 8 || !kv[0].equals(uuid)) {
                return null;
            }
            byte[] rgba = Files.readAllBytes(raw);
            float[] l0 = {Float.parseFloat(kv[2]), Float.parseFloat(kv[3]), Float.parseFloat(kv[4])};
            float[] l1 = {Float.parseFloat(kv[5]), Float.parseFloat(kv[6]), Float.parseFloat(kv[7])};
            return rgba.length == 64 * 64 * 4 ? new Skin(rgba, kv[1].equals("slim"), l0, l1) : null;
        } catch (Exception e) {
            return null;
        }
    }

    static void writeSkin(Path dir, String elementId, String uuid, Skin s) throws java.io.IOException {
        Files.createDirectories(dir);
        Files.write(skinFile(dir, elementId, ".rgba"), s.rgba);
        Files.writeString(skinFile(dir, elementId, ".txt"), uuid + " " + (s.slim ? "slim" : "wide") + " " + s.light0[0] + " " + s.light0[1]
                + " " + s.light0[2] + " " + s.light1[0] + " " + s.light1[1] + " " + s.light1[2] + "\n", StandardCharsets.UTF_8);
    }

    /**
     * Which arm model a captured draw used: its texture coordinates are compared with both meshes (the arms' boxes
     * differ). Null when the draw is not this model.
     */
    static Boolean slimFromUv(float[] uv) {
        for (boolean slim : new boolean[]{false, true}) {
            ByteBuffer b = ByteBuffer.allocate(PlayerModelMesh.VERTICES * PlayerModelMesh.STRIDE).order(ByteOrder.nativeOrder());
            new PlayerModelMesh(slim).write(new Matrix4f(), (p, xyz) -> {
                xyz[0] = 0;
                xyz[1] = 0;
                xyz[2] = 0;
            }, -1, 0, 10, 0xF000F0, b);
            boolean ok = uv.length >= PlayerModelMesh.VERTICES * 2 - 2;
            for (int i = 0; ok && i < Math.min(uv.length / 2, PlayerModelMesh.VERTICES); i++) {
                ok = Math.abs(b.getFloat(i * 36 + 16) - uv[i * 2]) < 1e-4 && Math.abs(b.getFloat(i * 36 + 20) - uv[i * 2 + 1]) < 1e-4;
            }
            if (ok) {
                return slim;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- pose

    /** Parallax shift in GUI pixels for this cursor (truncated like the real one: measured steps of whole pixels). */
    static int parallax(float intensity, float centre, float mouse) {
        return (int) ((centre - mouse) * intensity * 0.1f);
    }

    /**
     * The element's model vertices for this cursor: the posed model in GUI space (translation included), written into
     * {@code out} in the entity layout. ex, ey: the element's top-left; gw, gh: the GUI size.
     */
    void pose(PlayerModelMesh mesh, int ex, int ey, int gw, int gh, float mouseX, float mouseY, ByteBuffer out) {
        int mx = (int) mouseX, my = (int) mouseY; // the game's GUI cursor: truncated, negative outside the window
        float w = 0.6f * scale, h = 1.8f * scale;
        int px = parallax(parallaxX, gw / 2f, mx), py = parallax(parallaxY, gh / 2f, my);
        float cx = ex + (int) (w / 2) + px, cy = ey + (int) (h / 8) + py;
        float f2 = (float) Math.atan((cx - mx) / 40.0F), f3 = (float) Math.atan((cy - my) / 40.0F);
        // InventoryScreen.renderEntityInInventory: z 50 and a negative z scale (the depth order of the faces; the real draw
        // keeps the z flip in its ModelViewMat, measured on the large test modpack's live title to 0.0001 GUI px at the frame's cursor).
        Matrix4f root = new Matrix4f().translation(ex + w / 2 + px, ey + h + py, 50f)
                .scale(scale, scale, -scale)
                .rotateZ((float) Math.PI)
                .rotateX((float) Math.toRadians(f3 * 20.0F))
                .rotateY((float) Math.toRadians(-f2 * 20.0F))
                .scale(-1, -1, 1)
                .scale(0.9375F)
                .translate(0, -1.501F, 0);
        float headX = (float) Math.toRadians(-f3 * 20.0F), headY = (float) Math.toRadians(f2 * 20.0F);
        // HumanoidModel's idle arm sway (AnimationUtils.bobModelPart) at age 1, on top of the layout's own rotations.
        float swayZ = (float) (Math.cos(1.0F * 0.09F) * 0.05F + 0.05F), swayX = (float) (Math.sin(1.0F * 0.067F) * 0.05F);
        mesh.write(root, (part, xyz) -> {
            float[] r = switch (part) {
                case "head", "hat" -> new float[]{headX, headY, 0};
                case "right_arm", "right_sleeve" -> new float[]{rightArm[0] + swayX, rightArm[1], rightArm[2] + swayZ};
                case "left_arm", "left_sleeve" -> new float[]{leftArm[0] - swayX, leftArm[1], leftArm[2] - swayZ};
                case "right_leg", "right_pants" -> rightLeg;
                case "left_leg", "left_pants" -> leftLeg;
                default -> new float[]{0, 0, 0};
            };
            xyz[0] = r[0];
            xyz[1] = r[1];
            xyz[2] = r[2];
        }, 0xFFFFFFFF, 0, 10, 0xF000F0, out);
    }

    /** The name tag's pose for this cursor (font units in, GUI space out), or null without a name tag. */
    Matrix4f namePose(int ex, int ey, int gw, int gh, float mouseX, float mouseY) {
        int mx = (int) mouseX, my = (int) mouseY; // the game's GUI cursor: truncated, negative outside the window
        float w = 0.6f * scale, h = 1.8f * scale;
        int px = parallax(parallaxX, gw / 2f, mx), py = parallax(parallaxY, gh / 2f, my);
        float cy = ey + (int) (h / 8) + py;
        float f3 = (float) Math.atan((cy - my) / 40.0F);
        return new Matrix4f().translation(ex + w / 2 + px, ey + h + py, 50f)
                .scale(scale, scale, -scale)
                .rotateZ((float) Math.PI)
                .rotateX((float) Math.toRadians(f3 * 20.0F))
                .translate(0, 2.3F, 0)
                .rotateY((float) Math.PI)
                .scale(0.025F, -0.025F, 0.025F);
    }

    /** Glyph quads of the name in font units (x from -width/2, y 0..8) and the background box, for the name tag. */
    static List<float[]> nameQuads(VanillaTitle v, String name) {
        List<float[]> q = new ArrayList<>();
        int width = v.width(name);
        float x = -width / 2;
        for (char ch : name.toCharArray()) {
            if (ch != ' ') {
                q.add(new float[]{x, 0, x + 8, 8, ch});
            }
            x += v.advance(ch);
        }
        float x0 = -width / 2;
        q.add(new float[]{x0 - 1, -1, x0 + width + 1, 9, -1}); // the background, Font's effect box
        return q;
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "player model %s scale %.1f %s", name, scale, skin.slim ? "slim" : "wide");
    }
}

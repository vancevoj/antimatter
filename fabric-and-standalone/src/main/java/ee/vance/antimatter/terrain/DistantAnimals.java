package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.events.FastBus;
import ee.vance.antimatter.mixin.terrain.LivingLayersAccess;
import ee.vance.antimatter.oled.OledEntities;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.CowModel;
import net.minecraft.client.model.PigModel;
import net.minecraft.client.model.SheepModel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.entity.CowRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.SaddleLayer;
import net.minecraft.client.renderer.entity.layers.SheepFurLayer;
import net.minecraft.client.renderer.entity.PigRenderer;
import net.minecraft.client.renderer.entity.SheepRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Sheep;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import org.joml.Matrix4fc;

/** Only within one unmodified animal pass and the existing terrain motion and time limits. */
public final class DistantAnimals {
    public static final int MAX = 24;
    private final int[] appearance = new int[MAX];
    private final float[] gait = new float[MAX];
    private Object program;
    private boolean vanilla;
    private final int[] ids = new int[MAX], ticks = new int[MAX], lights = new int[MAX];
    private final double[] x = new double[MAX], y = new double[MAX], z = new double[MAX];
    private final float[] partial = new float[MAX];
    private int count;
    private boolean checked, plain;

    // One additional color and depth copy must pay for itself inside
    // the surface lifetime. Leave room for three draws on this device.
    static boolean worthSaving(long intervalNs, double motionPixels) {
        return intervalNs > 0 && intervalNs <= 5_000_000L / 3
                && motionPixels >= 0 && motionPixels < .55 / 3;
    }

    private boolean plain() {
        if (!checked) {
            checked = true;
            plain = ForeignPatches.touching("net.minecraft.client.renderer.LevelRenderer", "renderEntity") == null
                    && ForeignPatches.on("net.minecraft.client.renderer.entity.EntityRenderDispatcher",
                    "net.minecraft.client.renderer.entity.EntityRenderer",
                    "net.minecraft.client.renderer.entity.layers.SaddleLayer",
                    "net.minecraft.client.renderer.entity.layers.SheepFurLayer",
                    "net.minecraft.client.renderer.entity.LivingEntityRenderer",
                    "net.minecraft.client.renderer.entity.MobRenderer",
                    "net.minecraft.client.renderer.entity.CowRenderer",
                    "net.minecraft.client.renderer.entity.SheepRenderer",
                    "net.minecraft.client.renderer.entity.PigRenderer") == null;
        }
        var current = GameRenderer.getRendertypeEntityCutoutNoCullShader();
        if (program != current) {
            vanilla = false;
            program = current;
            var resources = Minecraft.getInstance().getResourceManager();
            for (String ext : new String[]{".json", ".vsh", ".fsh"}) {
                var file = ResourceLocation.withDefaultNamespace("shaders/core/rendertype_entity_cutout_no_cull" + ext);
                var resource = resources.getResource(file);
                if (resource.isEmpty() || !"vanilla".equals(resource.get().sourcePackId())) return false;
            }
            vanilla = true;
        }
        return plain && vanilla && current != null && FastBus.silent(RenderLivingEvent.Pre.class) && FastBus.silent(RenderLivingEvent.Post.class)
                && FastBus.silent(RenderNameTagEvent.class);
    }

    boolean accept(Entity e, int i, double cx, double cy, double cz, float pt, Matrix4fc m,
                   int width, int height, int rows, boolean match) {
        if (i >= MAX || match && (i >= count || ids[i] != e.getId() || ticks[i] != e.tickCount)) return false;
        var mc = Minecraft.getInstance();
        var type = e.getClass();
        if (type != Cow.class && type != Sheep.class && type != Pig.class) return false;
        Animal animal = (Animal) e;
        if (animal.isBaby() || animal.isLeashed() || animal.isSleeping() || animal.isInLove()
                || animal.isPassenger() || animal.isVehicle() || animal.isInvisible() || animal.isCurrentlyGlowing()
                || animal.isOnFire() || animal.hasCustomName() || animal.shouldShowName() || animal.isDeadOrDying()
                || animal.hurtTime > 0 || e.tickCount < 2 || mc.shouldEntityAppearGlowing(e)
                || e.antimatter$hasCustomOutlineRendering(mc.player) || mc.getEntityRenderDispatcher().shouldRenderHitBoxes()
                || OledEntities.tagOnly(e) || animal.getScale() != 1 || i == 0 && !plain()) return false;
        var dispatcher = mc.getEntityRenderDispatcher();
        var r = dispatcher.getRenderer(animal);
        if (!(r instanceof LivingEntityRenderer<?, ?> living) || !(r instanceof LivingLayersAccess access)
                || OledEntities.sideEffects(r.getClass())) return false;
        var layers = access.antimatter$livingLayers();
        var renderer = r.getClass();
        var model = living.getModel().getClass();
        int state = 0;
        if (animal instanceof Sheep sheep) {
            if (renderer != SheepRenderer.class || model != SheepModel.class || layers.size() != 1
                    || layers.getFirst().getClass() != SheepFurLayer.class || sheep.getHeadEatPositionScale(pt) != 0) return false;
            state = 1 + sheep.getColor().getId() + (sheep.isSheared() ? 16 : 0);
        } else if (animal instanceof Pig pig) {
            if (renderer != PigRenderer.class || model != PigModel.class || layers.size() != 1
                    || layers.getFirst().getClass() != SaddleLayer.class) return false;
            state = pig.isSaddled() ? 34 : 33;
        } else if (renderer != CowRenderer.class || model != CowModel.class || !layers.isEmpty()) return false;

        double px = e.xOld + pt * (e.getX() - e.xOld) - cx;
        double py = e.yOld + pt * (e.getY() - e.yOld) - cy;
        double pz = e.zOld + pt * (e.getZ() - e.zOld) - cz;
        double w = m.m03()*px + m.m13()*py + m.m23()*pz + m.m33();
        double v = m.m01()*px + m.m11()*py + m.m21()*pz + m.m31();
        // Enclose the whole animal in a three block radius, even near the top of the retained area.
        if (!inside(m, w, v, height, rows)) return false;
        int light = dispatcher.getPackedLightCoords(e, pt);
        if (!match) {
            appearance[i] = state;
            gait[i] = animal.walkAnimation.position(pt);
            ids[i] = e.getId();
            ticks[i] = e.tickCount;
            lights[i] = light;
            x[i] = px;
            y[i] = py;
            z[i] = pz;
            partial[i] = pt;
            count = i + 1;
            return true;
        }
        double dt = Math.abs(pt - partial[i]);
        double shift = DistantSurface.shift(m, x[i] - px, y[i] - py, z[i] - pz, w - 3, width, height);
        return appearance[i] == state && lights[i] == light && dt < .1 && shift < Math.min(1.05, height / 850.0)
                && Math.abs(gait[i] - animal.walkAnimation.position(pt)) < .025
                && Math.abs(animal.yBodyRot - animal.yBodyRotO) * dt < .75
                && Math.abs(animal.yHeadRot - animal.yHeadRotO) * dt < .75
                && Math.abs(animal.getXRot() - animal.xRotO) * dt < .75;
    }

    static boolean inside(Matrix4fc m, double w, double v, int height, int rows) {
        if (!(w > 40) || rows < 4 || height < rows || !Double.isFinite(w) || !Double.isFinite(v)) return false;
        double limit = (rows - 3) * 2.0 / height - 1;
        double a = m.m01() - limit * m.m03();
        double b = m.m11() - limit * m.m13();
        double c = m.m21() - limit * m.m23();
        return v + 3 * Math.sqrt(a*a + b*b + c*c) < limit * w;
    }
}

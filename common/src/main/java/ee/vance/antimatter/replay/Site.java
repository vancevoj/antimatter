package ee.vance.antimatter.replay;

import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * Every getter a sentinel watches, with a way to ask it again. A renderer that read only keyable sites gets a cached
 * stream keyed on the exact values it read: each frame the sites are re-evaluated (on the current player, camera,
 * crosshair target), and any change re-renders that block entity before it is drawn. Equal output keeps the cache
 * with the new values; different output drops it. Sites whose value changes every frame (wall clock, frame timer,
 * view matrices) or that cannot be asked again (entity queries) are not keyable and keep the old rule: normal path.
 */
public enum Site {
    // Entities: the local player, the camera entity, or another entity.
    ENTITY_X(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).getX();
        }
    },
    ENTITY_Y(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).getY();
        }
    },
    ENTITY_Z(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).getZ();
        }
    },
    ENTITY_POSITION(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).position();
        }
    },
    ENTITY_BLOCK_POSITION(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).blockPosition();
        }
    },
    ENTITY_EYE(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).getEyePosition();
        }
    },
    ENTITY_EYE_PT(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).getEyePosition((Float) a);
        }
    },
    ENTITY_DIST_VEC(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).distanceToSqr((Vec3) a);
        }
    },
    ENTITY_DIST_XYZ(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            double[] p = (double[]) a;
            return ((Entity) r).distanceToSqr(p[0], p[1], p[2]);
        }
    },
    ENTITY_DIST_ENTITY(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).distanceToSqr((Entity) a);
        }
    },
    ENTITY_DISTANCE_TO(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).distanceTo((Entity) a);
        }
    },
    ENTITY_X_ROT(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).getXRot();
        }
    },
    ENTITY_Y_ROT(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).getYRot();
        }
    },
    ENTITY_VIEW(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).getViewVector((Float) a);
        }
    },
    ENTITY_LOOK(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).getLookAngle();
        }
    },
    ENTITY_SHIFT(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).isShiftKeyDown();
        }
    },
    ENTITY_CROUCH(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Entity) r).isCrouching();
        }
    },
    LIVING_HAND(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((LivingEntity) r).getItemInHand((InteractionHand) a);
        }
    },
    LIVING_MAIN_HAND(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((LivingEntity) r).getMainHandItem();
        }
    },
    LIVING_OFF_HAND(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((LivingEntity) r).getOffhandItem();
        }
    },
    LIVING_USE_ITEM(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((LivingEntity) r).getUseItem();
        }
    },
    LIVING_USING(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((LivingEntity) r).isUsingItem();
        }
    },
    PLAYER_SCOPING(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((Player) r).isScoping();
        }
    },
    LOCAL_VIEW_X(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((LocalPlayer) r).getViewXRot((Float) a);
        }
    },
    LOCAL_VIEW_Y(Taint.ENTITY) {
        Object eval(Object r, Object a) {
            return ((LocalPlayer) r).getViewYRot((Float) a);
        }
    },
    // Camera.
    CAMERA_POSITION(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return ((Camera) r).getPosition();
        }
    },
    CAMERA_BLOCK_POSITION(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return ((Camera) r).getBlockPosition();
        }
    },
    CAMERA_ROTATION(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return new org.joml.Quaternionf(((Camera) r).rotation());
        }
    },
    CAMERA_LOOK(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return new org.joml.Vector3f(((Camera) r).getLookVector());
        }
    },
    CAMERA_UP(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return new org.joml.Vector3f(((Camera) r).getUpVector());
        }
    },
    CAMERA_LEFT(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return new org.joml.Vector3f(((Camera) r).getLeftVector());
        }
    },
    CAMERA_ENTITY(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return ((Camera) r).getEntity();
        }
    },
    CAMERA_FLUID(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return ((Camera) r).getFluidInCamera();
        }
    },
    CAMERA_X_ROT(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return ((Camera) r).getXRot();
        }
    },
    CAMERA_Y_ROT(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return ((Camera) r).getYRot();
        }
    },
    CAMERA_DETACHED(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return ((Camera) r).isDetached();
        }
    },
    MC_CAMERA_ENTITY(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return ((Minecraft) r).getCameraEntity();
        }
    },
    OPTIONS_CAMERA_TYPE(Taint.CAMERA) {
        Object eval(Object r, Object a) {
            return Minecraft.getInstance().options.getCameraType();
        }
    },
    // Crosshair target: always asked of the current Minecraft.hitResult (a new object every pick).
    HIT_LOCATION(Taint.HIT_LOCATION) {
        Object eval(Object r, Object a) {
            return r instanceof HitResult h ? h.getLocation() : null;
        }
    },
    HIT_TYPE(Taint.HIT) {
        Object eval(Object r, Object a) {
            return r instanceof HitResult h ? h.getType() : null;
        }
    },
    HIT_BLOCK_POS(Taint.HIT) {
        Object eval(Object r, Object a) {
            return r instanceof BlockHitResult h ? h.getBlockPos() : null;
        }
    },
    HIT_DIRECTION(Taint.HIT) {
        Object eval(Object r, Object a) {
            return r instanceof BlockHitResult h ? h.getDirection() : null;
        }
    },
    HIT_INSIDE(Taint.HIT) {
        Object eval(Object r, Object a) {
            return r instanceof BlockHitResult h && h.isInside();
        }
    },
    HIT_ENTITY(Taint.HIT) {
        Object eval(Object r, Object a) {
            return r instanceof EntityHitResult h ? h.getEntity() : null;
        }
    },
    // Level time and weather: change per tick, so the cache is re-checked per tick instead of per frame.
    LEVEL_GAME_TIME(Taint.TIME) {
        Object eval(Object r, Object a) {
            return ((Level) r).getGameTime();
        }
    },
    LEVEL_DAY_TIME(Taint.TIME) {
        Object eval(Object r, Object a) {
            return ((Level) r).getDayTime();
        }
    },
    LEVEL_RAIN(Taint.TIME) {
        Object eval(Object r, Object a) {
            return ((Level) r).getRainLevel((Float) a);
        }
    },
    LEVEL_THUNDER(Taint.TIME) {
        Object eval(Object r, Object a) {
            return ((Level) r).getThunderLevel((Float) a);
        }
    },
    // Input.
    KEY_DOWN(Taint.INPUT) {
        Object eval(Object r, Object a) {
            return ((KeyMapping) r).isDown();
        }
    },
    SCREEN_SHIFT(Taint.INPUT) {
        Object eval(Object r, Object a) {
            return Screen.hasShiftDown();
        }
    },
    SCREEN_CONTROL(Taint.INPUT) {
        Object eval(Object r, Object a) {
            return Screen.hasControlDown();
        }
    },
    SCREEN_ALT(Taint.INPUT) {
        Object eval(Object r, Object a) {
            return Screen.hasAltDown();
        }
    };

    /** Who to ask again: the recorded object, or whatever currently plays that role. */
    static final byte ROLE_SELF = 0;
    static final byte ROLE_PLAYER = 1;
    static final byte ROLE_CAMERA_ENTITY = 2;
    static final byte ROLE_HIT = 3;

    final int bit;

    Site(int bit) {
        this.bit = bit;
    }

    abstract Object eval(Object receiver, Object arg);

    boolean isHit() {
        return this.ordinal() >= HIT_LOCATION.ordinal() && this.ordinal() <= HIT_ENTITY.ordinal();
    }

    /** One recorded read: site, who was asked (by role), argument, value seen. */
    static final class Read {
        final Site site;
        final byte role;
        final Object receiver;
        final Object arg;
        Object value;

        Read(Site site, byte role, Object receiver, Object arg, Object value) {
            this.site = site;
            this.role = role;
            this.receiver = receiver;
            this.arg = arg;
            this.value = value;
        }

        boolean sameCall(Site s, Object recv, Object a) {
            return site == s && receiver == recv && (arg == a || (arg instanceof double[] x && a instanceof double[] y
                    ? java.util.Arrays.equals(x, y) : Objects.equals(arg, a)));
        }

        /** Asks again now. Taint must be off. */
        Object current(Minecraft mc) {
            Object r = switch (role) {
                case ROLE_PLAYER -> mc.player;
                case ROLE_CAMERA_ENTITY -> mc.getCameraEntity();
                case ROLE_HIT -> mc.hitResult;
                default -> receiver;
            };
            if (r == null && !isHitRole()) {
                return Changed.MARK;
            }
            if (r instanceof Entity e && e.isRemoved()) {
                return Changed.MARK;
            }
            try {
                return site.eval(r, arg);
            } catch (RuntimeException ex) {
                // The role now has another kind of holder (spectating a boat after a mob: ClassCastException), or a
                // mod getter threw: either way the key cannot be confirmed, so the slow path (guarded) re-renders.
                return Changed.MARK;
            }
        }

        private boolean isHitRole() {
            return role == ROLE_HIT;
        }

        boolean unchanged(Minecraft mc) {
            Object now = current(mc);
            if (now == Changed.MARK) {
                return false;
            }
            return same(value, now);
        }
    }

    enum Changed {
        MARK
    }

    static boolean same(Object a, Object b) {
        if (a == b) {
            return true;
        }
        if (a instanceof ItemStack x && b instanceof ItemStack y) {
            return ItemStack.matches(x, y);
        }
        return a != null && a.equals(b);
    }

    /** Values that may be mutated later (item stacks, JOML vectors) are copied when recorded. */
    static Object snapshot(Object v) {
        if (v instanceof ItemStack s) {
            return s.copy();
        }
        if (v instanceof org.joml.Quaternionf q) {
            return new org.joml.Quaternionf(q);
        }
        if (v instanceof org.joml.Vector3f f) {
            return new org.joml.Vector3f(f);
        }
        return v;
    }
}

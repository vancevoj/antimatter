package ee.vance.antimatter.neo;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.EventBus;
import net.neoforged.bus.ListenerList;
import net.neoforged.neoforge.client.event.RenderItemInFrameEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.renderstate.RenderStateExtensions;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Who wants to be told by NeoForge when entities are drawn. Listeners were written for the game thread, so the kinds
 * they are told about stay there ({@code modern/Company}).
 */
public final class Listeners {
    private static final Pattern CLASS = Pattern.compile("(?:[a-z_][\\w]*\\.){1,}[A-Z]\\w*");
    private static Method list;
    private static Map<Class<?>, ?> changes;
    private static boolean unreadable;

    static {
        try {
            list = EventBus.class.getDeclaredMethod("getListenerList", Class.class);
            list.setAccessible(true);
            var f = RenderStateExtensions.class.getDeclaredField("ENTITY");
            f.setAccessible(true);
            changes = (Map<Class<?>, ?>) f.get(null);
        } catch (ReflectiveOperationException | RuntimeException otherVersion) {
            unreadable = true;
        }
    }

    private Listeners() {
    }

    private static Object[] of(Class<?> event) {
        try {
            return ((ListenerList) list.invoke(NeoForge.EVENT_BUS, event)).getListeners();
        } catch (ReflectiveOperationException | RuntimeException e) {
            unreadable = true;
            return new Object[0];
        }
    }

    private static final Class<?>[] LIVING = {RenderLivingEvent.Pre.class, RenderLivingEvent.Post.class}, PLAYER = {RenderPlayerEvent.Pre.class, RenderPlayerEvent.Post.class},
            NAMES = {RenderNameTagEvent.CanRender.class, RenderNameTagEvent.DoRender.class}, FRAMES = {RenderItemInFrameEvent.class};

    /** Changes whenever somebody comes or goes. */
    public static int stamp() {
        if (unreadable) return -1;
        int n = changes.size();
        for (Class<?>[] group : new Class<?>[][]{LIVING, PLAYER, NAMES, FRAMES}) for (Class<?> c : group) n = n * 31 + of(c).length;
        return n;
    }

    /** Null: nobody but NeoForge and Antimatter themselves. */
    private static String who(Predicate<String> known, Class<?>... events) {
        for (Class<?> e : events) {
            for (Object l : of(e)) {
                Matcher m = CLASS.matcher(l.toString());
                String first = null;
                while (m.find()) if (!known.test(m.group())) {
                    first = m.group();
                    break;
                }
                if (first == null) {
                    // Nothing but known names in it: a listener of the loader or ours, if it names anybody at all.
                    if (CLASS.matcher(l.toString()).find()) continue;
                    first = "another mod";
                }
                return first;
            }
        }
        return null;
    }

    public static String listener(EntityRenderer<?, ?> r, Predicate<String> known) {
        if (unreadable) return "somebody may listen";
        String who = r instanceof LivingEntityRenderer<?, ?, ?> ? who(known, LIVING) : null;
        if (who == null && r instanceof AvatarRenderer<?>) who = who(known, PLAYER);
        if (who == null && r instanceof ItemFrameRenderer<?>) who = who(known, FRAMES);
        if (who == null) who = who(known, NAMES);
        if (who != null) return who;
        for (var e : changes.entrySet()) {
            if (e.getKey().isInstance(r) && e.getValue() instanceof Collection<?> c) for (Object x : c) if (!known.test(x.getClass().getName())) return x.getClass().getName();
        }
        return null;
    }

    public static boolean draws(ItemStack worn, Predicate<String> known) {
        IClientItemExtensions x = IClientItemExtensions.of(worn);
        return x != IClientItemExtensions.DEFAULT && !known.test(x.getClass().getName());
    }

    /** Somebody switched parts of the model off for this one: only the game's own way of drawing asks for that. */
    public static boolean marked(EntityRenderState s) {
        return s.getModelPartVisibility() != null;
    }
}

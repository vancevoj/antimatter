package ee.vance.antimatter.install;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.platform.container.ContainerHandleVirtual;
import org.spongepowered.asm.launch.platform.container.IContainerHandle;
import org.spongepowered.asm.logging.*;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformerFactory;
import org.spongepowered.asm.service.*;

import java.io.InputStream;
import java.net.URL;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Lets Mixin work on class files that somebody hands over: the installer's (loader-free edition) or the ones being loaded (Forge). */
public final class PatchService extends MixinServiceAbstract implements IClassProvider, IClassBytecodeProvider {
    /** Class bytes by internal name, or null. Set before Mixin starts. */
    public interface Source { byte[] get(String name); }

    public static volatile Source source;
    static volatile IMixinTransformerFactory factory;

    @Override public String getName() { return "Antimatter"; }
    @Override public boolean isValid() { return true; }
    @Override public IClassProvider getClassProvider() { return this; }
    @Override public IClassBytecodeProvider getBytecodeProvider() { return this; }
    @Override public ITransformerProvider getTransformerProvider() { return null; }
    @Override public IClassTracker getClassTracker() { return null; }
    @Override public IMixinAuditTrail getAuditTrail() { return null; }
    @Override public IAdviceProvider getAdviceProvider() { return null; }
    @Override public IFeatureValidator getFeatureValidator() { return null; }
    @Override public Collection<String> getPlatformAgents() { return Collections.singletonList("org.spongepowered.asm.launch.platform.MixinPlatformAgentDefault"); }
    @Override public IContainerHandle getPrimaryContainer() { return new ContainerHandleVirtual(getName()); }
    @Override public InputStream getResourceAsStream(String name) { return PatchService.class.getClassLoader().getResourceAsStream(name); }
    @Override public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel() { return MixinEnvironment.CompatibilityLevel.JAVA_8; }
    @Override protected ILogger createLogger(String name) { return new Log(name); }

    @Override public void offer(IMixinInternal internal) {
        if (internal instanceof IMixinTransformerFactory) factory = (IMixinTransformerFactory) internal;
        super.offer(internal);
    }

    public static IMixinTransformerFactory factory() { return factory; }

    @Override public URL[] getClassPath() { return new URL[0]; }
    @Override public Class<?> findClass(String name) throws ClassNotFoundException { return Class.forName(name, true, PatchService.class.getClassLoader()); }
    @Override public Class<?> findClass(String name, boolean init) throws ClassNotFoundException { return Class.forName(name, init, PatchService.class.getClassLoader()); }
    @Override public Class<?> findAgentClass(String name, boolean init) throws ClassNotFoundException { return findClass(name, init); }

    @Override public ClassNode getClassNode(String name) throws ClassNotFoundException { return getClassNode(name, true, ClassReader.EXPAND_FRAMES); }
    @Override public ClassNode getClassNode(String name, boolean transform) throws ClassNotFoundException { return getClassNode(name, transform, ClassReader.EXPAND_FRAMES); }
    @Override public ClassNode getClassNode(String name, boolean transform, int flags) throws ClassNotFoundException {
        byte[] b = source.get(name.replace('.', '/'));
        if (b == null) throw new ClassNotFoundException(name);
        ClassNode n = new ClassNode();
        new ClassReader(b).accept(n, flags);
        return n;
    }

    public static final class Boot implements IMixinServiceBootstrap {
        @Override public String getName() { return "Antimatter"; }
        @Override public String getServiceClassName() { return PatchService.class.getName(); }
        @Override public void bootstrap() { }
    }

    /** Warnings and errors only; the installer shows its own progress. */
    static final class Log extends LoggerAdapterAbstract {
        static final boolean ALL = Boolean.getBoolean("antimatter.patch.log");
        Log(String id) { super(id); }
        @Override public String getType() { return "Antimatter"; }
        @Override public void catching(Level level, Throwable t) { if (level.ordinal() <= Level.WARN.ordinal()) t.printStackTrace(); }
        @Override public void log(Level level, String message, Object... params) {
            if (level.ordinal() > Level.WARN.ordinal() && !ALL) return;
            FormattedMessage m = new FormattedMessage(message, params);
            System.err.println("[patches/" + level + "] " + m.getMessage());
            if (m.hasThrowable()) m.getThrowable().printStackTrace();
        }
        @Override public void log(Level level, String message, Throwable t) {
            if (level.ordinal() > Level.WARN.ordinal() && !ALL) return;
            System.err.println("[patches/" + level + "] " + message);
            t.printStackTrace();
        }
        @Override public <T extends Throwable> T throwing(T t) { return t; }
    }

    public static final class Values implements IGlobalPropertyService {
        private static final class Key implements IPropertyKey {
            final String name;
            Key(String name) { this.name = name; }
            @Override public boolean equals(Object o) { return o instanceof Key && ((Key) o).name.equals(name); }
            @Override public int hashCode() { return name.hashCode(); }
        }
        private final Map<IPropertyKey, Object> map = new ConcurrentHashMap<IPropertyKey, Object>();
        @Override public IPropertyKey resolveKey(String name) { return new Key(name); }
        @SuppressWarnings("unchecked") @Override public <T> T getProperty(IPropertyKey k) { return (T) map.get(k); }
        @Override public void setProperty(IPropertyKey k, Object v) { if (v == null) map.remove(k); else map.put(k, v); }
        @SuppressWarnings("unchecked") @Override public <T> T getProperty(IPropertyKey k, T d) { Object v = map.get(k); return v == null ? d : (T) v; }
        @Override public String getPropertyString(IPropertyKey k, String d) { Object v = map.get(k); return v == null ? d : v.toString(); }
    }
}

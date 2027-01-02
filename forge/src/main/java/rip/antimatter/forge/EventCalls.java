package rip.antimatter.forge;

import rip.antimatter.core.Feature;
import net.minecraftforge.fml.common.eventhandler.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.lang.reflect.Field;
import java.util.concurrent.ConcurrentHashMap;

/** Compile the loader's ordered listener array into direct call sites. A changed
 * registration gives us a new array. No mod classes are inspected or changed. */
public final class EventCalls {
    private static final String BUS="net/minecraftforge/fml/common/eventhandler/EventBus";
    private static final String EVENT="Lnet/minecraftforge/fml/common/eventhandler/Event;";
    private static final String OWNER="rip/antimatter/forge/EventCalls";

    static byte[] patch(byte[] data) {
        ClassReader reader=new ClassReader(data);
        if ("java/lang/Object".equals(reader.getClassName())) return data;
        boolean calls=false;
        char[] chars=new char[reader.getMaxStringLength()];
        for(int i=1;i<reader.getItemCount();i++) {
            int at=reader.getItem(i);
            if (at>0 && reader.readByte(at-1)==7 && BUS.equals(reader.readUTF8(at,chars))) {
                calls=true; break;
            }
        }
        if (!calls) return data;
        ClassWriter out=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM5,out) {
            @Override public MethodVisitor visitMethod(int access,String method,String descriptor,String signature,String[] exceptions) {
                MethodVisitor to=super.visitMethod(access,method,descriptor,signature,exceptions);
                return new MethodVisitor(Opcodes.ASM5,to) {
                    @Override public void visitMethodInsn(int op,String owner,String name,String desc,boolean itf) {
                        if (op==Opcodes.INVOKEVIRTUAL && owner.equals(BUS) && name.equals("post") && desc.equals("("+EVENT+")Z"))
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,OWNER,"post","(L"+BUS+";"+EVENT+")Z",false);
                        else super.visitMethodInsn(op,owner,name,desc,itf);
                    }
                };
            }
        },0);
        return out.toByteArray();
    }

    private static final class Access {
        final Field id=field(EventBus.class,"busID");
        final Field closed=field(EventBus.class,"shutdown");
        final Field errors=field(EventBus.class,"exceptionHandler");
        final Field context=field(ASMEventHandler.class,"GETCONTEXT");
        final Field receiver=field(ASMEventHandler.class,"handler");
        final Field info=field(ASMEventHandler.class,"subInfo");
        final Field filter=field(ASMEventHandler.class,"filter");
        static Field field(Class<?> cls,String name) {
            try {
                Field result=cls.getDeclaredField(name);
                result.setAccessible(true);
                return result;
            } catch (ReflectiveOperationException | RuntimeException unsupported) { return null; }
        }
    }

    private static final class Step {
        final IEventListener listener;
        final boolean check;
        final Object key;
        final IEventListener fallback;
        Step(IEventListener original,Access a) throws IllegalAccessException {
            fallback=original;
            if (original.getClass()==ASMEventHandler.class && a.context!=null && !a.context.getBoolean(null)
                    && a.receiver!=null && a.info!=null && a.filter!=null && a.receiver.get(original)!=null) {
                listener=(IEventListener)a.receiver.get(original);
                check=!((SubscribeEvent)a.info.get(original)).receiveCanceled();
                key=a.filter.get(original);
            } else {
                listener=original; check=false; key=null;
            }
        }
        void accept(Event event) {
            if (check && event.isCancelable() && event.isCanceled()) return;
            if (key!=null) {
                if (!Feature.EVENTS_ROUTE.on()) { fallback.invoke(event); return; }
                if (((IGenericEvent<?>)event).getGenericType()!=key) return;
            }
            listener.invoke(event);
        }
    }

    private static final class Plans {
        static final Access api=new Access();
        static final ConcurrentHashMap<IEventListener[],Step[]> plans=new ConcurrentHashMap<>();
        static Step[] compile(IEventListener[] raw) throws IllegalAccessException {
            Step[] steps=plans.get(raw);
            if (steps==null) {
                steps=new Step[raw.length];
                for (int i=0;i<raw.length;i++) steps[i]=new Step(raw[i],api);
                if (plans.size()>=128) plans.clear();
                plans.put(raw,steps);
            }
            return steps;
        }
    }

    public static int plans() { return Plans.plans.size(); }

    public static boolean post(EventBus bus,Event event) {
        if (!Feature.EVENTS_COMPILED.on() || bus.getClass()!=EventBus.class) return bus.post(event);
        Access api=Plans.api;
        if (api.id==null || api.closed==null || api.errors==null) return bus.post(event);
        IEventListener[] raw;
        IEventExceptionHandler errors;
        Step[] steps;
        try {
            if (api.closed.getBoolean(bus)) return false;
            errors=(IEventExceptionHandler)api.errors.get(bus);
            raw=event.getListenerList().getListeners(api.id.getInt(bus));
            steps=Plans.compile(raw);
        } catch (IllegalAccessException | LinkageError unsuitable) { return bus.post(event); }

        int i=0;
        try {
            // Distinct, stable call sites for the usual short lists. Increment
            // after each successful call so Forge sees its original error index.
            while (i+8<=steps.length) {
                steps[i].accept(event); i++;
                steps[i].accept(event); i++;
                steps[i].accept(event); i++;
                steps[i].accept(event); i++;
                steps[i].accept(event); i++;
                steps[i].accept(event); i++;
                steps[i].accept(event); i++;
                steps[i].accept(event); i++;
            }
            switch (steps.length-i) {
                case 7: steps[i].accept(event); i++;
                case 6: steps[i].accept(event); i++;
                case 5: steps[i].accept(event); i++;
                case 4: steps[i].accept(event); i++;
                case 3: steps[i].accept(event); i++;
                case 2: steps[i].accept(event); i++;
                case 1: steps[i].accept(event); i++;
                default: break;
            }
        } catch (Throwable failure) {
            errors.handleException(bus,event,raw,i,failure);
            if (failure instanceof Error) throw (Error)failure;
            if (failure instanceof RuntimeException) throw (RuntimeException)failure;
            throw new RuntimeException(failure);
        }
        return event.isCancelable() && event.isCanceled();
    }
}

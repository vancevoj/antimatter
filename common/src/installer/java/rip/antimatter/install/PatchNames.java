package rip.antimatter.install;

import rip.antimatter.core.Feature;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

public final class PatchNames {
    private static final AtomicLong sequence=new AtomicLong();
    public static UUID next() {
        return Feature.BOOT_MIXIN_FIXED.on() ? new UUID(0x414d4958494eL,sequence.incrementAndGet()) : UUID.randomUUID();
    }
}

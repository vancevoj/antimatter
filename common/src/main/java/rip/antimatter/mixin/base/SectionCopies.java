package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.mesher.Snapshots;

@Mixin(ExtendedBlockStorage.class)
abstract class SectionCopies implements Snapshots.Version {
    @Unique private volatile Snapshots.Snapshot am$snapshot;
    @Unique private volatile int am$version;
    @Unique private int am$writing;
    @Override public int am$version() { return am$version; }
    @Override public Snapshots.Snapshot am$current() { return am$snapshot; }
    @Override public void am$publish(Snapshots.Snapshot copy) { am$snapshot=copy; }

    @Inject(method={"setExtBlockID","setExtBlockMetadata","setBlockLSBArray","setBlockMSBArray","setBlockMetadataArray","removeInvalidBlocks"},at=@At("HEAD"))
    private void am$change(CallbackInfo ci) { if (am$writing++==0) { am$version++; am$snapshot=null; } }
    @Inject(method={"setExtBlockID","setExtBlockMetadata","setBlockLSBArray","setBlockMSBArray","setBlockMetadataArray","removeInvalidBlocks"},at=@At("RETURN"))
    private void am$finish(CallbackInfo ci) { if (--am$writing==0) am$version++; }
}

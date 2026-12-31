package ee.vance.antimatter.mixin.wgsurface;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.worldgen.surface.Columns;
import ee.vance.antimatter.worldgen.surface.Rules;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.ChunkTerrainBuilder;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** worldgen.surface: columns of new chunks are filled stretch by stretch (see {@link Rules}, {@link Columns}). */
@Mixin(ChunkTerrainBuilder.class)
abstract class TerrainBuilderMixin {
    @Unique private Rules antimatter$rules;
    @Unique private Columns antimatter$columns;
    @Unique private CarvingMask antimatter$mask;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/material/rule/MaterialRule;compile(Lnet/minecraft/world/level/levelgen/material/MaterialRuleContext;)Lnet/minecraft/world/level/levelgen/material/rule/RuleEvaluator;"))
    private RuleEvaluator antimatter$compile(MaterialRule rule, MaterialRuleContext context, Operation<RuleEvaluator> compile) {
        Rules rules = Rules.of(rule, context);
        if (rules == null) return compile.call(rule, context);
        this.antimatter$rules = rules;
        return new RuleEvaluator() { // only for somebody else who asks
            private RuleEvaluator game;

            @Override
            public BlockState tryApply(int x, int y, int z) {
                if (game == null) game = compile.call(rule, context);
                return game.tryApply(x, y, z);
            }
        };
    }

    @Inject(method = "fillChunk", at = @At("HEAD"))
    private void antimatter$begin(ChunkAccess chunk, NoiseChunk noise, CarvingMask mask, CallbackInfo ci) {
        this.antimatter$mask = mask;
        if (this.antimatter$rules != null) this.antimatter$columns = new Columns(this.antimatter$rules, chunk);
    }

    @Inject(method = "fillColumn", at = @At("HEAD"), cancellable = true)
    private void antimatter$fill(ChunkAccess chunk, NoiseColumn column, int x, int z, CarvingMask.Column carved, Aquifer aquifer, CallbackInfo ci) {
        Columns columns = this.antimatter$columns;
        if (columns == null) return;
        columns.fill(column, x, z, this.antimatter$mask, aquifer);
        ci.cancel();
    }
}

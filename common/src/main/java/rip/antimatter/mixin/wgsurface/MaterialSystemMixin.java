package rip.antimatter.mixin.wgsurface;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.worldgen.surface.Rules;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.MaterialSystem;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Only the pass over a new chunk. Keep the game's block writes, carving and fluid checks. */
@Mixin(MaterialSystem.class)
abstract class MaterialSystemMixin {
    @WrapOperation(method = "buildSurface", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/material/rule/MaterialRule;compile(Lnet/minecraft/world/level/levelgen/material/MaterialRuleContext;)Lnet/minecraft/world/level/levelgen/material/rule/RuleEvaluator;"))
    private RuleEvaluator antimatter$compile(MaterialRule rule, MaterialRuleContext context, Operation<RuleEvaluator> game) {
        Rules rules = Rules.of(rule, context);
        return rules != null ? rules : game.call(rule, context);
    }
}

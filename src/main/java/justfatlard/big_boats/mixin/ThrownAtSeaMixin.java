package justfatlard.big_boats.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import justfatlard.big_boats.ship.ShotsAtSea;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Anything thrown or fired but an arrow, looking for the block in its path, finds a sailing ship's
 * hull: see {@link ShotsAtSea}. Snowballs, eggs, potions, pearls, fireballs and the rest all look here.
 */
@Mixin(ProjectileUtil.class)
public abstract class ThrownAtSeaMixin {
	@WrapOperation(method = "getHitResult", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/Level;clipIncludingBorder(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
	private static BlockHitResult bigBoats$hull(Level level, ClipContext context, Operation<BlockHitResult> original,
			@Local(argsOnly = true) Entity shot) {
		return ShotsAtSea.clip(level, context, original.call(level, context), shot);
	}
}

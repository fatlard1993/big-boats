package justfatlard.big_boats.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import justfatlard.big_boats.ship.ShotsAtSea;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** An arrow or trident looking for the block in its path finds a sailing ship's hull: see {@link ShotsAtSea}. */
@Mixin(AbstractArrow.class)
public abstract class ArrowsAtSeaMixin {
	@WrapOperation(method = "tick", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/Level;clipIncludingBorder(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
	private BlockHitResult bigBoats$hull(Level level, ClipContext context, Operation<BlockHitResult> original) {
		return ShotsAtSea.clip(level, context, original.call(level, context), (Entity) (Object) this);
	}
}

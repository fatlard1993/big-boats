package justfatlard.big_boats.mixin;

import justfatlard.big_boats.ship.sea.AtSea;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Fire may be set beside a ship's blocks in her stretch of {@link AtSea} where it could be set
 * beside them in port: on an empty place it can burn in. The game refuses anywhere past the world's
 * bounds, which the stretches are by design; what is set there lights her through
 * {@code Hold#setBlock}. A nether portal is never lit up there.
 */
@Mixin(BaseFireBlock.class)
public abstract class FireAtSeaMixin {
	@Inject(method = "canBePlacedAt", at = @At("HEAD"), cancellable = true)
	private static void bigBoats$besideHer(Level level, BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
		if (AtSea.at(level, pos) == null) return;
		cir.setReturnValue(level.getBlockState(pos).isAir() && BaseFireBlock.getState(level, pos).canSurvive(level, pos));
	}
}

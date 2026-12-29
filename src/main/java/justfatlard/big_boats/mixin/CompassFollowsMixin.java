package justfatlard.big_boats.mixin;

import justfatlard.big_boats.ship.Lodestones;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.CompassItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A compass linked to a lodestone built into a ship follows her: see {@link Lodestones}. */
@Mixin(CompassItem.class)
public class CompassFollowsMixin {
	@Inject(method = "inventoryTick", at = @At("HEAD"))
	private void bigBoats$follow(ItemStack stack, ServerLevel level, Entity holder, EquipmentSlot slot, CallbackInfo ci) {
		Lodestones.follow(stack, level);
	}
}

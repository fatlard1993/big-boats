package justfatlard.big_boats.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.block.HelmBlock;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Two helms combine on an anvil as two swords do. The game only lets things that wear out do that. Answered by the server
 * alone, whoever's client has this mod: most have only Pandorical, and one path is one path tested.
 */
@Mixin(AnvilMenu.class)
public abstract class HelmsCombineMixin extends ItemCombinerMenu {
	@Shadow private int repairItemCountCost;

	private HelmsCombineMixin(MenuType<?> type, int id, Inventory inventory, ContainerLevelAccess access,
			ItemCombinerMenuSlotDefinition slots) {
		super(type, id, inventory, access, slots);
	}

	/** The second time the game asks: whether two of the same thing may be put together. The third is about repairing. */
	@ModifyExpressionValue(method = "createResult",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;isDamageableItem()Z", ordinal = 1))
	private boolean bigBoats$helmsToo(boolean wearsOut) {
		return wearsOut || !player.level().isClientSide() && inputSlots.getItem(0).is(BigBoats.HELM_ITEM);
	}

	/** The last thing it does with a job it takes. */
	@ModifyArg(method = "createResult", index = 1,
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/ResultContainer;setItem(ILnet/minecraft/world/item/ItemStack;)V", ordinal = 4))
	private ItemStack bigBoats$oneHelmOfThem(ItemStack result) {
		if (player.level().isClientSide() || !result.is(BigBoats.HELM_ITEM)) return result;
		HelmBlock.showRod(result, player.level());
		if (inputSlots.getItem(1).is(BigBoats.HELM_ITEM)) {
			// Helms stack, and with nothing said here every one in the second slot is used up.
			repairItemCountCost = 1;
			// The client works the job out as refused, empties its result slot and drops the price to nothing.
			// Recorded here, or a result or a price no different from the last is never sent again.
			setRemoteSlot(getResultSlot(), ItemStack.EMPTY);
			((SentDataAccessor) this).bigBoats$sentData().set(0, 0);
		}
		return result;
	}
}

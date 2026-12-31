package justfatlard.big_boats.gametest;

import java.util.List;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.block.HelmBlock;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/** Two helms on an anvil make one with what both had, the rod drawn on it, and only one of a stack is used. */
public final class HelmsCombine implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getServer().runOnServer(s -> {
				ServerPlayer player = world.getConnection().getServerPlayer();
				ServerLevel level = s.overworld();
				player.setGameMode(GameType.SURVIVAL);
				player.setExperienceLevels(100);
				BlockPos at = player.blockPosition().offset(1, 0, 0);
				level.setBlockAndUpdate(at, Blocks.ANVIL.defaultBlockState());
				player.openMenu(Blocks.ANVIL.defaultBlockState().getMenuProvider(level, at));
				AnvilMenu menu = (AnvilMenu) player.containerMenu;

				ItemStack tonnage = helm(level, BigBoats.TONNAGE, 2), rod = helm(level, BigBoats.WINDBORNE, 1);
				ItemStack both = combine(menu, tonnage, rod);
				check(HelmBlock.tonnageOf(both, level) == 2 && HelmBlock.levelOf(both, level, BigBoats.WINDBORNE) == 1,
					"a Tonnage II helm and one with a breeze rod made " + both + " " + both.getEnchantments());
				check(both.has(DataComponents.CUSTOM_MODEL_DATA)
					&& both.get(DataComponents.CUSTOM_MODEL_DATA).strings().equals(List.of(HelmBlock.WINDBORNE_MODEL)), "the rod is not drawn on the helm that took it over");
				check(menu.getCost() > 0, "it costs nothing");

				both = combine(menu, rod, tonnage);
				check(HelmBlock.tonnageOf(both, level) == 2 && HelmBlock.levelOf(both, level, BigBoats.WINDBORNE) == 1, "the other way round made " + both);

				ItemStack higher = combine(menu, tonnage, tonnage);
				check(HelmBlock.tonnageOf(higher, level) == 3, "two of Tonnage II made " + HelmBlock.tonnageOf(higher, level));

				ItemStack plain = new ItemStack(BigBoats.HELM_ITEM);
				check(combine(menu, tonnage, plain).isEmpty(), "a plain helm was used up for nothing");
				check(combine(menu, new ItemStack(BigBoats.HELM_ITEM, 2), tonnage).isEmpty(), "one helm enchanted two");
				check(combine(menu, tonnage, new ItemStack(Items.DIAMOND_HELMET)).isEmpty(), "a helm took a helmet");
				check(combine(menu, new ItemStack(Items.CARVED_PUMPKIN), new ItemStack(Items.CARVED_PUMPKIN)).isEmpty(), "two pumpkins combined");

				combine(menu, ItemStack.EMPTY, ItemStack.EMPTY);
				player.getInventory().setItem(9, tonnage.copy());
				player.getInventory().setItem(10, rod.copyWithCount(3));
			});
			context.waitFor(client -> client.gui.screen() instanceof AnvilScreen && client.player.containerMenu.getSlot(4).getItem().getCount() == 3);

			// As a player does it, whose game works the same job out for itself and refuses it.
			for (int slot : new int[] {3, 0, 4, 1}) click(context, slot);
			shown(context, "with two helms in");
			context.runOnClient(client -> client.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
				.findFirst().orElseThrow().setValue(" "));
			context.waitTicks(5);
			shown(context, "with a name begun");
			click(context, 2);
			world.getServer().runOnServer(s -> {
				ServerPlayer player = world.getConnection().getServerPlayer();
				ItemStack taken = player.containerMenu.getCarried(), left = player.containerMenu.getSlot(1).getItem();
				check(HelmBlock.levelOf(taken, s.overworld(), BigBoats.WINDBORNE) == 1 && HelmBlock.tonnageOf(taken, s.overworld()) == 2, "taking it gave " + taken);
				check(player.containerMenu.getSlot(0).getItem().isEmpty() && left.getCount() == 2, "of three helms in the second slot " + left.getCount() + " are left");
				check(player.experienceLevel < 100, "it cost no levels");
			});
			check(context.computeOnClient(client -> client.player.containerMenu.getSlot(1).getItem().getCount()) == 2, "the screen shows other helms left than there are");
		}
	}

	private static void shown(ClientGameTestContext context, String when) {
		check(context.computeOnClient(client -> client.player.containerMenu.getSlot(2).getItem().is(BigBoats.HELM_ITEM)), when + ", the helm they make is not on the screen");
		check(context.computeOnClient(client -> ((AnvilMenu) client.player.containerMenu).getCost()) > 0, when + ", the screen has no price and will not hand the helm over");
	}

	private static void click(ClientGameTestContext context, int slot) {
		context.runOnClient(client -> client.gameMode.handleContainerInput(client.player.containerMenu.containerId, slot, 0, ContainerInput.PICKUP, client.player));
		context.waitTicks(5);
	}

	private static ItemStack combine(AnvilMenu menu, ItemStack left, ItemStack right) {
		menu.getSlot(0).set(left.copy());
		menu.getSlot(1).set(right.copy());
		return menu.getSlot(menu.getResultSlot()).getItem();
	}

	private static ItemStack helm(ServerLevel level, ResourceKey<Enchantment> key, int by) {
		ItemStack helm = new ItemStack(BigBoats.HELM_ITEM);
		helm.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), by);
		return helm;
	}

	private static void check(boolean holds, String otherwise) {
		if (!holds) throw new AssertionError(otherwise);
	}
}

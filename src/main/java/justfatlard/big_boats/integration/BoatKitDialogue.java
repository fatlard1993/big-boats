package justfatlard.big_boats.integration;

import justfatlard.big_boats.BigBoats;
import justfatlard.village_quests.api.DialogueRegistry;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;

/**
 * A fisherman who will sell you the start of a ship.
 *
 * <p>Not a quest, because nothing here needs doing: this is a shop, and the
 * thing being sold is mostly the knowledge that a ship is possible at all.
 * Multiblock boats have no entry in any recipe book, no ore to find and nothing
 * in the world that hints at them, so the first hull anyone builds is the one
 * somebody told them they could build.
 *
 * <p>The kit is deliberately not a ship. It is planks, a helm and one bottle:
 * enough to make the idea concrete and not nearly enough to skip the building.
 *
 * <p>The christening bottle is the real gift: a ship starts with one, and
 * nothing in the world says that an empty glass bottle makes the next.
 */
public final class BoatKitDialogue {
	private BoatKitDialogue() {}

	private static final String OPTION_ID = "big-boats:kit";

	/** Late. A fisherman does not fit out a stranger. */
	private static final int MIN_REPUTATION = 50;

	private static final int PRICE = 24;
	private static final int PLANKS = 32;

	private static final ResourceKey<Recipe<?>> HELM_RECIPE = recipe("helm");
	private static final ResourceKey<Recipe<?>> BOTTLE_RECIPE = recipe("christening_bottle");

	private static ResourceKey<Recipe<?>> recipe(String path) {
		return ResourceKey.create(Registries.RECIPE,
			Identifier.fromNamespaceAndPath(BigBoats.MOD_ID, path));
	}

	public static void register() {
		DialogueRegistry.registerProfessionDialogue("fisherman", (villager, player, reputation) ->
			List.of(new DialogueRegistry.DialogueOption(
				OPTION_ID,
				Component.literal("Can I get a bigger boat?"),
				MIN_REPUTATION, Integer.MAX_VALUE)));

		// Asking is asking and paying is paying. The old handler charged the
		// moment the question was clicked; now the fisherman makes the offer,
		// and the emeralds only move on the button that says they will.
		DialogueRegistry.registerRichDialogueHandler(OPTION_ID, (villager, player, optionId) ->
			DialogueRegistry.Reply.of("You can build one as big as you like! For " + PRICE
					+ " emeralds, I'll give you some planks, a helm and a bottle to start with, and tell you how to do it.")
				.option("Pay " + PRICE + " emeralds", BoatKitDialogue::sell)
				.walkAway("Not today, thank you."));
	}

	private static DialogueRegistry.Reply sell(net.minecraft.world.entity.npc.villager.Villager villager,
			ServerPlayer player, String optionId) {
		if (countEmeralds(player) < PRICE) {
			return DialogueRegistry.Reply.of("You don't have enough. It costs " + PRICE + " emeralds. Come back when you have them.")
				.walkAway("I'll come back.");
		}

		if (!takeEmeralds(player)) {
			return DialogueRegistry.Reply.of("I couldn't take the emeralds. Please try again.")
				.walkAway("I'll try again.");
		}

		give(player, new ItemStack(Items.OAK_PLANKS, PLANKS));
		give(player, new ItemStack(BigBoats.HELM_ITEM));
		give(player, new ItemStack(BigBoats.CHRISTENING_BOTTLE));

		// The recipes are the half worth paying for: the helm's turns up only once
		// you hold its parts, and nothing hints that a bottle christens anything.
		player.awardRecipesByKey(List.of(HELM_RECIPE, BOTTLE_RECIPE));

		return DialogueRegistry.Reply.of(
			"Build your ship out of blocks, and put the helm where you want to stand and steer. Then use the bottle on the "
				+ "ship, and it turns into a real boat that sails. I've shown you how to make more helms and bottles "
				+ "too.")
			.walkAway("Thank you!");
	}

	private static int countEmeralds(ServerPlayer player) {
		int found = 0;
		for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
			if (stack.is(Items.EMERALD)) found += stack.getCount();
		}
		return found;
	}

	/**
	 * @return whether the full price was actually taken. The caller used to assume it was, on the
	 *         strength of a count taken earlier in the same tick; anything that made the count and
	 *         the take see different inventories handed out a free kit.
	 */
	private static boolean takeEmeralds(ServerPlayer player) {
		int remaining = PRICE;
		for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
			if (remaining <= 0) return true;
			if (!stack.is(Items.EMERALD)) continue;

			int taken = Math.min(remaining, stack.getCount());
			stack.shrink(taken);
			remaining -= taken;
		}
		return remaining <= 0;
	}

	private static void give(ServerPlayer player, ItemStack stack) {
		if (!player.getInventory().add(stack)) {
			player.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
		}
	}
}

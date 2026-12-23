package justfatlard.big_boats.taxi;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import justfatlard.big_boats.ShipLockCommand;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipLock;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

/** Naming where a ship lies, so a helmsman can be told to sail there. */
public final class BerthCommand {
	private BerthCommand() {}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) ->
			dispatcher.register(Commands.literal("ship-berth")
				.then(Commands.literal("name").then(Commands.argument("name", StringArgument.greedyString()).executes(BerthCommand::name)))
				.then(Commands.literal("forget").then(Commands.argument("name", StringArgument.greedyString())
					.suggests(SuggestionProviders.serverOnly((server, context, builder) -> SuggestionContext.suggest(
						Berths.of(server).all().stream().map(Berths.Berth::name), builder)))
					.executes(BerthCommand::forget)))
				.then(Commands.literal("list").executes(BerthCommand::list))));
	}

	private static boolean mayChange(ServerPlayer player, Berths.Berth berth) {
		return berth.owner().equals(player.getUUID()) || player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
	}

	private static int name(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		String name = StringArgument.getString(context, "name").strip().replaceAll("\\s+", " ");
		// What ends a line of a program would cut the name short in one.
		if (name.isEmpty() || name.length() > Berths.LONGEST_NAME || name.contains(";") || name.contains("//")) {
			source.sendFailure(Component.translatable("big-boats.berth.bad_name", Berths.LONGEST_NAME));
			return 0;
		}
		MultiBlockShipEntity ship = ShipLockCommand.shipInHand(source);
		if (ship == null) return 0;
		if (!ship.isDocked()) {
			source.sendFailure(Component.translatable("big-boats.berth.not_docked"));
			return 0;
		}
		if (!ship.permits(player.getUUID(), ShipLock.Use.PILOT)) {
			source.sendFailure(Component.translatable("big-boats.ship.locked", ship.getLock().ownerName()));
			return 0;
		}
		Berths berths = Berths.of(source.getServer());
		Berths.Berth before = berths.find(name);
		if (before != null && !mayChange(player, before)) {
			source.sendFailure(Component.translatable("big-boats.berth.not_yours", before.name(), before.ownerName()));
			return 0;
		}
		berths.set(new Berths.Berth(name, GlobalPos.of(source.getLevel().dimension(), ship.getHelmBlockPos()),
			(float) Math.toDegrees(ship.getYawRadians()), before == null ? player.getUUID() : before.owner(),
			before == null ? player.getGameProfile().name() : before.ownerName()));
		source.sendSuccess(() -> Component.translatable("big-boats.berth.named", name), false);
		return 1;
	}

	private static int forget(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		Berths berths = Berths.of(source.getServer());
		Berths.Berth berth = berths.find(StringArgument.getString(context, "name"));
		if (berth == null) {
			source.sendFailure(Component.translatable("big-boats.berth.none", StringArgument.getString(context, "name")));
			return 0;
		}
		if (!mayChange(source.getPlayerOrException(), berth)) {
			source.sendFailure(Component.translatable("big-boats.berth.not_yours", berth.name(), berth.ownerName()));
			return 0;
		}
		berths.remove(berth.name());
		source.sendSuccess(() -> Component.translatable("big-boats.berth.forgotten", berth.name()), false);
		return 1;
	}

	private static int list(CommandContext<CommandSourceStack> context) {
		var all = Berths.of(context.getSource().getServer()).all();
		if (all.isEmpty()) {
			context.getSource().sendSuccess(() -> Component.translatable("big-boats.berth.list_empty"), false);
			return 0;
		}
		for (Berths.Berth berth : all) {
			var at = berth.helm().pos();
			context.getSource().sendSuccess(() -> Component.translatable("big-boats.berth.list_line", berth.name(), at.getX(), at.getZ(), berth.ownerName()), false);
		}
		return all.size();
	}
}

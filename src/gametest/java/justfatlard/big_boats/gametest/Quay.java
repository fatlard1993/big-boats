package justfatlard.big_boats.gametest;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import justfatlard.big_boats.ship.Christening;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.taxi.Berths;
import justfatlard.pandorical.api.PandoricalApi;
import justfatlard.pandorical.npc.Npc;
import justfatlard.pandorical.protocol.ScreenActionC2S;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A sea dug for a ferry: a ship at Harbour Town in the north, Lighthouse in the south alongside a pier,
 * and an island between them on the straight line. The player is on her deck with three emeralds.
 */
final class Quay {
	static final int WIDE = 34, LONG = 62;

	final ClientGameTestContext context;
	final TestSingleplayerContext world;
	final TestServerContext server;
	/** The sea's middle at deck height, one above the water. */
	final BlockPos middle;
	final BlockPos harbour, lighthouse;
	MultiBlockShipEntity ship;
	int blocks;

	Quay(ClientGameTestContext context, TestSingleplayerContext world) {
		this.context = context;
		this.world = world;
		this.server = world.getServer();
		world.getConnection().waitForChunksRender();
		this.server.runCommand("gamerule advance_time false");
		this.server.runCommand("gamerule spawn_mobs false");
		this.server.runCommand("gamemode spectator @a");
		this.middle = this.server.computeOnServer(s -> this.player().blockPosition());
		int x = this.middle.getX(), y = this.middle.getY(), z = this.middle.getZ();
		this.server.runCommand("forceload add %d %d %d %d".formatted(x - WIDE - 16, z - LONG - 16, x + WIDE + 16, z + LONG + 16));
		context.waitTicks(20);
		this.fill(x - WIDE, y - 3, z - LONG, x + WIDE, y - 1, z + LONG, "minecraft:water");
		this.fill(x - WIDE, y, z - LONG, x + WIDE, y + 10, z + LONG, "minecraft:air");
		this.fill(x - 8, y - 3, z - 4, x + 8, y + 2, z + 4, "minecraft:stone");
		this.harbour = new BlockPos(x, y + 1, z - 40);
		this.lighthouse = new BlockPos(x + 6, y + 1, z + 40);
		// The pier she lies along at Lighthouse, a block of water between.
		this.fill(x + 10, y - 3, z + 30, x + 11, y, z + 50, "minecraft:stone_bricks");
		this.launch(this.harbour);
	}

	ServerPlayer player() {
		return this.world.getConnection().getServerPlayer();
	}

	ServerLevel level(MinecraftServer s) {
		return s.overworld();
	}

	/** Five wide and nine long, a chest and a mast aboard, her helm forward of the middle. */
	MultiBlockShipEntity launch(BlockPos helm) {
		int x = helm.getX(), y = helm.getY(), z = helm.getZ();
		this.fill(x - 2, y - 2, z - 3, x + 2, y - 1, z + 5, "minecraft:oak_planks");
		this.fill(x, y, z + 4, x, y + 3, z + 4, "minecraft:oak_log");
		this.server.runCommand("setblock %d %d %d minecraft:chest".formatted(x + 2, y, z));
		this.server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, y, z));
		this.context.waitTicks(5);
		return this.ask(s -> {
			Christening.Outcome outcome = Christening.launch(this.level(s), helm, ship -> {});
			check(outcome instanceof Christening.Launched, "not launched: " + outcome);
			this.ship = ((Christening.Launched) outcome).ship();
			this.blocks = this.ship.getBlockCount();
			return this.ship;
		});
	}

	void nameBerths() {
		this.run(s -> {
			Berths berths = Berths.of(s);
			berths.set(new Berths.Berth("Harbour Town", GlobalPos.of(this.level(s).dimension(), this.harbour), 0, this.player().getUUID(), "tester"));
			berths.set(new Berths.Berth("Lighthouse", GlobalPos.of(this.level(s).dimension(), this.lighthouse), 0, this.player().getUUID(), "tester"));
		});
	}

	/** The player on deck behind the helm, in survival, with this many emeralds in hand and nothing else. */
	void board(int emeralds) {
		this.run(s -> {
			ServerPlayer player = this.player();
			player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
			player.getInventory().clearContent();
			if (emeralds > 0) player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD, emeralds));
			Vec3 spot = this.ship.pose().toWorldPoint(new Vec3(1.5, 0, 2.5));
			player.teleportTo(spot.x, spot.y, spot.z);
		});
		this.context.waitTicks(15);
	}

	Npc npc(String handle, String program) {
		Npc npc = this.ask(s -> {
			Vec3 spot = this.ship.pose().toWorldPoint(new Vec3(0.5, 0, 1.5));
			return PandoricalApi.npcs().create(this.level(s), spot, 0F, handle, this.player().getUUID());
		});
		this.context.waitTicks(10);
		this.run(s -> {
			var parsed = npc.runProgram(program);
			check(parsed.ok(), "the program does not parse: " + parsed.problems());
		});
		this.context.waitTicks(5);
		return npc;
	}

	int emeralds() {
		return this.ask(s -> this.player().getInventory().countItem(Items.EMERALD));
	}

	/** Ticks until it holds, or -1. */
	int until(int most, BooleanSupplier done) {
		for (int ticks = 0; ticks <= most; ticks += 5) {
			if (this.ask(s -> done.getAsBoolean())) return Math.max(ticks, 1);
			this.context.waitTicks(5);
		}
		return -1;
	}

	void press(String component) {
		check(this.until(200, () -> {
			String screen = PandoricalApi.screensImpl().openScreenId(this.player().getUUID());
			return screen != null && screen.startsWith("pandorical_dialog:");
		}) > 0, "no question was asked");
		this.run(s -> PandoricalApi.screensImpl().handleAction(this.player(), new ScreenActionC2S(
			PandoricalApi.screensImpl().openScreenId(this.player().getUUID()), component, "click", java.util.Map.of())));
	}

	/** She lies docked with every block she had. */
	void whole(String when) {
		this.run(s -> {
			check(this.ship.isDocked(), when + ", she is not docked");
			check(this.ship.getBlockCount() == this.blocks, when + ", she has " + this.ship.getBlockCount() + " blocks of " + this.blocks);
			int standing = 0;
			for (BlockPos at : this.ship.getDockedBlockPositions()) if (!this.level(s).getBlockState(at).isAir()) standing++;
			check(standing == this.blocks, when + ", " + standing + " of her " + this.blocks + " blocks stand in the world");
			List<?> spilt = this.level(s).getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(this.middle).inflate(120));
			check(spilt.isEmpty(), when + ", items lie about: " + spilt);
			long ships = this.level(s).getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(this.middle).inflate(120)).size();
			check(ships >= 1, when + ", no ship");
		});
	}

	void playerOnDeck(String when) {
		this.context.waitTicks(25);
		this.run(s -> check(this.ship.isAboard(this.player()) && !this.player().isInWater(),
			when + ", the passenger is at " + this.player().position() + " and she at " + this.ship.position()));
	}

	void at(BlockPos berth, String when) {
		this.run(s -> check(this.ship.getHelmBlockPos().equals(berth), when + ", her helm is at " + this.ship.getHelmBlockPos() + ", not " + berth));
	}

	<T> T ask(Function<MinecraftServer, T> what) {
		return this.server.computeOnServer(what::apply);
	}

	void run(java.util.function.Consumer<MinecraftServer> what) {
		this.server.runOnServer(what::accept);
	}

	static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}

	static void said(String what) {
		org.slf4j.LoggerFactory.getLogger("taxi").info("[taxi] {}", what);
	}

	/** In slabs, since /fill stops at 32768 blocks. */
	void fill(int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		int slab = Math.max(1, 32768 / ((x2 - x1 + 1) * (z2 - z1 + 1)));
		for (int y = y1; y <= y2; y += slab) {
			this.server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y, z1, x2, Math.min(y2, y + slab - 1), z2, block));
		}
	}
}

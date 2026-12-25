package justfatlard.big_boats.gametest;

import java.util.List;

import justfatlard.big_boats.ship.Christening;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A lead tied to a fence on a ship, by a player's own clicks: in port, carried out to sea with her,
 * untied, and tied again to a fence that is by then only drawn. Then somebody is towed astern on a
 * shield, with Shield Surf beside, and she docks and loses the fence.
 */
public final class LeadsAtSea implements FabricClientGameTest {
	private static final Identifier RIDING = Identifier.fromNamespaceAndPath("shield-surf", "riding");
	private static final int WIDE = 70;

	private ClientGameTestContext context;
	private TestServerContext server;
	private TestServerConnection connection;
	private MultiBlockShipEntity ship;
	private ShipBlock stern;

	@Override
	public void runTest(ClientGameTestContext context) {
		// A smoke run is the SmokeTest's; this builds a world, so only a full run comes here.
		if (!Smoke.full()) return;
		this.context = context;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			this.server = world.getServer();
			this.connection = world.getConnection();
			this.connection.waitForChunksRender();
			this.server.runCommand("gamerule advance_time false");
			this.server.runCommand("gamerule spawn_mobs false");
			this.server.runCommand("gamemode spectator @a");
			BlockPos origin = this.server.computeOnServer(s -> this.player().blockPosition());
			this.launch(origin);
			this.tiedInPort();
			this.outToSea();
			this.untiedAndTiedAtSea();
			this.towedAstern(origin);
			this.backInPort();
		}
	}

	/** A plain raft, a fence at either end so that one of them is astern whichever way she heads. */
	private void launch(BlockPos origin) {
		int x = origin.getX(), y = origin.getY(), z = origin.getZ();
		this.server.runCommand("forceload add %d %d %d %d".formatted(x - WIDE, z - WIDE, x + WIDE, z + WIDE));
		this.context.waitTicks(20);
		this.fill(x - WIDE, y - 3, z - WIDE, x + WIDE, y - 1, z + WIDE, "minecraft:water");
		this.fill(x - WIDE, y, z - WIDE, x + WIDE, y + 8, z + WIDE, "minecraft:air");
		this.fill(x - 2, y - 1, z - 4, x + 2, y - 1, z + 4, "minecraft:oak_planks");
		this.server.runCommand("setblock %d %d %d minecraft:oak_fence".formatted(x, y, z - 4));
		this.server.runCommand("setblock %d %d %d minecraft:oak_fence".formatted(x, y, z + 4));
		this.server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, y, z));
		this.context.waitTicks(5);
		this.server.runOnServer(s -> {
			Christening.Outcome outcome = Christening.launch(s.overworld(), new BlockPos(x, y, z), ship -> {});
			check(outcome instanceof Christening.Launched, "not launched: " + outcome);
			this.ship = ((Christening.Launched) outcome).ship();
			Vec3 bow = Vec3.atLowerCornerOf(this.ship.getHelmFacing().getUnitVec3i());
			for (ShipBlock block : this.ship.getBlocks()) {
				boolean astern = block.relativePos().x() * bow.x + block.relativePos().z() * bow.z < 0;
				if (block.blockState().is(BlockTags.FENCES) && astern) this.stern = block;
			}
			check(this.stern != null, "no fence astern");
		});
		this.server.runCommand("gamemode survival @a");
	}

	private void tiedInPort() {
		this.hold(new ItemStack(Items.LEAD), ItemStack.EMPTY);
		this.clickStern();
		this.tied("in port");
	}

	/** She sails with a cow at the helm, since a ship docks when her last rider gets off. */
	private void outToSea() {
		this.server.runOnServer(s -> {
			check(this.ship.tryMount(this.player()), "the ship takes its pilot");
			this.ship.undock();
			var cow = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
			cow.snapTo(this.ship.getX(), this.ship.getY(), this.ship.getZ(), 0, 0);
			s.overworld().addFreshEntity(cow);
			check(cow.startRiding(this.ship, true, false), "a second rider to keep her sailing");
			this.player().stopRiding();
		});
		this.context.waitTicks(20);
		this.server.runOnServer(s -> check(!this.ship.isDocked(), "she did not put to sea"));
		this.tied("cast off");
	}

	private void untiedAndTiedAtSea() {
		this.hold(ItemStack.EMPTY, ItemStack.EMPTY);
		this.clickStern();
		this.server.runOnServer(s -> {
			check(this.cleat() == null, "a click did not untie the lead at sea");
			check(this.player().getInventory().countItem(Items.LEAD) == 1, "untied, the lead did not come back: " + this.player().getInventory().countItem(Items.LEAD));
		});
		this.hold(new ItemStack(Items.LEAD), ItemStack.EMPTY);
		// Aimed over the rail at nothing, a lead stays in the hand.
		this.server.runOnServer(s -> this.player().connection.teleport(this.player().getX(), this.player().getY(), this.player().getZ(), 0, -80));
		this.context.waitTicks(3);
		this.context.getInput().pressKey(options -> options.keyUse);
		this.context.waitTicks(3);
		this.server.runOnServer(s -> check(this.cleat() == null, "a lead used on the sky was tied to the ship"));
		this.clickStern();
		this.tied("at sea");
	}

	private void towedAstern(BlockPos origin) {
		double water = origin.getY();
		// Looking up first: use pressed with the fence still in view would untie the lead.
		this.server.runOnServer(s -> this.player().connection.teleport(this.player().getX(), this.player().getY(), this.player().getZ(), 0, -80));
		this.hold(ItemStack.EMPTY, new ItemStack(Items.SHIELD));
		Vec3 from = this.server.computeOnServer(s -> {
			Vec3 behind = this.at(0.5).subtract(this.heading().scale(4));
			this.player().connection.teleport(behind.x, water + 3, behind.z, this.player().getYRot(), -40);
			return behind;
		});
		this.context.getInput().holdKey(options -> options.keyUse);
		this.context.waitTicks(3);
		this.server.runOnServer(s -> check(this.surfing() && this.cleat() != null, "no ride began behind the ship: riding " + this.surfing() + ", lead " + this.cleat()));
		double[] low = {1000}, far = {0};
		for (int tick = 0; tick < 170; tick++) {
			this.server.runOnServer(s -> {
				thrust(this.ship);
				low[0] = Math.min(low[0], this.player().getY());
				far[0] = Math.max(far[0], this.player().position().distanceTo(this.at(0.75)));
			});
			this.context.waitTick();
		}
		this.server.runOnServer(s -> {
			double gone = this.player().position().distanceTo(from);
			System.out.println("[big-boats] towed astern " + gone + " blocks, the lead out to " + far[0] + ", she at " + this.ship.speed() + " a tick");
			check(this.surfing(), "the ride ended " + gone + " blocks on, at " + this.player().position() + ", lowest " + low[0]);
			check(gone > 30, "towed astern, the rider only got " + gone + " blocks");
			check(low[0] >= water - 0.01, "the rider sank to " + low[0] + " on water at " + water);
			CopperGolem cleat = this.cleat();
			check(cleat != null, "the lead came off under way");
			check(Math.abs(cleat.getKnownMovement().horizontalDistance() - this.ship.speed()) < 0.02,
				"the lead's end says it goes " + cleat.getKnownMovement() + " on a ship at " + this.ship.speed());
			double off = cleat.position().add(cleat.getLeashOffset()).distanceTo(this.at(0.75));
			check(off < 2.5 * this.ship.speed() + 0.1, "the lead's end is " + off + " from its fence");
		});
	}

	private void backInPort() {
		this.server.runOnServer(s -> this.ship.getPassengers().forEach(Entity::stopRiding));
		this.context.waitTicks(10);
		BlockPos fence = this.server.computeOnServer(s -> {
			check(this.ship.isDocked(), "she did not dock");
			return BlockPos.containing(this.at(0.5));
		});
		this.server.runOnServer(s -> {
			check(s.overworld().getBlockState(fence).is(BlockTags.FENCES), "no fence where her stern fence docked");
			check(this.cleat() != null, "docking let go of the lead");
			check(this.surfing(), "docking ended the ride");
			this.player().getInventory().removeItem(new ItemStack(Items.LEAD));
			s.overworld().destroyBlock(fence, false);
		});
		this.context.waitTicks(3);
		this.server.runOnServer(s -> {
			check(this.cleat() == null, "the lead is still tied to a fence that is gone");
			check(this.player().getInventory().countItem(Items.LEAD) == 1, "with its fence gone, the lead was lost: "
				+ this.player().getInventory().countItem(Items.LEAD));
			List<CopperGolem> left = s.overworld().getEntitiesOfClass(CopperGolem.class, new AABB(fence).inflate(100));
			check(left.isEmpty(), "left behind: " + left);
		});
		this.context.getInput().releaseKey(options -> options.keyUse);
	}

	/** Stood on deck two blocks inboard of the stern fence, looking at it as a player would, and one press of use. */
	private void clickStern() {
		this.server.runOnServer(s -> {
			Vec3 fence = this.at(0.5);
			Vec3 stand = fence.add(this.heading().scale(1.6));
			Vec3 look = fence.subtract(stand.x, this.ship.getY() + this.player().getEyeHeight(), stand.z);
			float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
			float pitch = (float) -Math.toDegrees(Math.atan2(look.y, look.horizontalDistance()));
			this.player().connection.teleport(stand.x, this.ship.getY(), stand.z, yaw, pitch);
		});
		this.context.waitTicks(10);
		this.context.getInput().pressKey(options -> options.keyUse);
		this.context.waitTicks(5);
	}

	private void hold(ItemStack main, ItemStack off) {
		this.server.runOnServer(s -> {
			this.player().getInventory().clearContent();
			this.player().setItemSlot(EquipmentSlot.MAINHAND, main);
			this.player().setItemSlot(EquipmentSlot.OFFHAND, off);
		});
		this.context.waitTicks(3);
	}

	private void tied(String when) {
		this.server.runOnServer(s -> {
			CopperGolem cleat = this.cleat();
			check(cleat != null, when + ", no lead runs from the ship to the player");
			check(this.player().getInventory().countItem(Items.LEAD) == 0, when + ", the lead is still in the player's hand");
			double off = cleat.position().add(cleat.getLeashOffset()).distanceTo(this.at(0.75));
			check(off < 0.2, when + ", the lead's end is " + off + " from its fence");
		});
	}

	/** The ship's end of a lead this player holds. */
	private CopperGolem cleat() {
		List<Leashable> held = Leashable.leashableInArea(this.player(), leashed -> leashed.getLeashHolder() == this.player());
		check(held.size() <= 1, "more than one lead: " + held);
		return held.isEmpty() ? null : (CopperGolem) held.getFirst();
	}

	/** The stern fence where she lies now, this far up it. */
	private Vec3 at(double up) {
		var rel = this.stern.relativePos();
		return this.ship.pose().toWorldPoint(new Vec3(rel.x() + 0.5, rel.y() + up, rel.z() + 0.5));
	}

	/** The way she goes under a forward throttle. */
	private Vec3 heading() {
		Vec3 fence = this.at(0);
		Vec3 helm = this.ship.pose().helmCenter();
		return new Vec3(helm.x - fence.x, 0, helm.z - fence.z).normalize();
	}

	private boolean surfing() {
		var friction = this.player().getAttribute(Attributes.FRICTION_MODIFIER);
		return friction != null && friction.hasModifier(RIDING);
	}

	private ServerPlayer player() {
		return this.connection.getServerPlayer();
	}

	/** One tick of full ahead, the way her pilot's W gives it. */
	private static void thrust(MultiBlockShipEntity ship) {
		try {
			var physics = field(ship, "physics");
			physics.getClass().getMethod("applyAcceleration", float.class, Direction.class, float.class)
				.invoke(physics, 1.0F, field(ship, "helmFacing"), field(ship, "yawRadians"));
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not drive the ship", e);
		}
	}

	private static Object field(Object owner, String name) throws ReflectiveOperationException {
		var field = owner.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return field.get(owner);
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}

	/** In slabs, since /fill stops at 32768 blocks. */
	private void fill(int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		int slab = Math.max(1, 32768 / ((x2 - x1 + 1) * (z2 - z1 + 1)));
		for (int y = y1; y <= y2; y += slab) {
			this.server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y, z1, x2, Math.min(y2, y + slab - 1), z2, block));
		}
	}
}

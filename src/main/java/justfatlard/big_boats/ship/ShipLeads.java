package justfatlard.big_boats.ship;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.util.RelativeBlockPos;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Leads tied to a ship's fences: click one with a lead, in port or at sea, and the lead runs from the
 * fence to your hand, wherever she goes.
 *
 * <p>The game draws a lead only from something that can wear one, and a fence cannot, so the ship's end
 * is worn by a small copper golem nobody can see, kept inside the post. Fence Posts does the same
 * ashore, and its golem stays with a fence that casting off takes out of the world; a ship's own fence
 * is therefore answered here first.
 */
public final class ShipLeads {
	private ShipLeads() {}

	/** Shield Surf tows a rider behind whatever carries this tag and has them on a lead. */
	private static final String TOWS = "shield-surf.tows";
	private static final Identifier BEFORE_FENCE_POSTS = Identifier.fromNamespaceAndPath(BigBoats.MOD_ID, "ship_fences");

	private static final double SCALE = 0.75;
	/** Where on a fence a lead is tied, up from its foot. */
	private static final double TIED_AT = 0.75;
	/** Ticks of sailing a click may be late by: the deck a player aims from is a round trip old. */
	private static final int LATEST_CLICK = 8;
	/** Fences on from her own that still count as hers: she takes them aboard when she casts off. */
	private static final int NEW_RAILING = 16;

	private static final Set<Cleat> CLEATS = new HashSet<>();

	public static void register() {
		UseBlockCallback.EVENT.addPhaseOrdering(BEFORE_FENCE_POSTS, Event.DEFAULT_PHASE);
		UseBlockCallback.EVENT.register(BEFORE_FENCE_POSTS, ShipLeads::onUseBlock);
		UseItemCallback.EVENT.register(ShipLeads::onUseItem);
		// Before either is saved: a cleat is not, so its lead has to be back in a pocket by then.
		// Not DISCONNECT, which can come on the network's thread.
		ServerPlayerEvents.LEAVE.register(player -> {
			for (Cleat cleat : List.copyOf(CLEATS)) if (cleat.getLeashHolder() == player) cleat.dropLeash();
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			for (Cleat cleat : List.copyOf(CLEATS)) cleat.dropLeash();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> CLEATS.clear());
	}

	/** Whether this is the ship's end of a lead, which goes where its fence goes and nowhere else. */
	static boolean isCleat(Entity entity) {
		return entity instanceof Cleat;
	}

	/** In port her fences are blocks like any other. */
	private static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
		if (!(level instanceof ServerLevel world) || !mayTie(player, hand)) return InteractionResult.PASS;
		BlockPos pos = hit.getBlockPos();
		if (!world.getBlockState(pos).is(BlockTags.FENCES)) return InteractionResult.PASS;
		for (MultiBlockShipEntity ship : shipsNear(player)) {
			if (ship.isDocked() && hers(ship, world, pos)) {
				return tie(world, ship, relative(ship, pos), player, hand);
			}
		}
		return InteractionResult.PASS;
	}

	/**
	 * At sea they are only drawn, so a click on one reaches the server as a lead used on nothing, and
	 * what it was aimed at is found here.
	 */
	private static InteractionResult onUseItem(Player player, Level level, InteractionHand hand) {
		if (!(level instanceof ServerLevel world) || !mayTie(player, hand)) return InteractionResult.PASS;
		for (MultiBlockShipEntity ship : shipsNear(player)) {
			RelativeBlockPos fence = aimedAt(ship, player);
			if (fence != null) return tie(world, ship, fence, player, hand);
		}
		return InteractionResult.PASS;
	}

	/** Somebody with an animal in tow is tying that up, which is the game's to do. */
	private static boolean mayTie(Player player, InteractionHand hand) {
		return player.getItemInHand(hand).is(Items.LEAD)
			&& !player.isSpectator()
			&& Leashable.leashableInArea(player, held -> held.getLeashHolder() == player).isEmpty();
	}

	private static List<MultiBlockShipEntity> shipsNear(Player player) {
		return player.level().getEntitiesOfClass(MultiBlockShipEntity.class,
			player.getBoundingBox().inflate(ShipConfig.SHIP_OVERLAP_SEARCH_RANGE));
	}

	private static RelativeBlockPos relative(MultiBlockShipEntity ship, BlockPos pos) {
		return RelativeBlockPos.fromLocal(ship.pose().toLocalPoint(Vec3.atCenterOf(pos)));
	}

	/** One of the blocks she last sailed with, or railing put up since and joined to them. */
	private static boolean hers(MultiBlockShipEntity ship, ServerLevel world, BlockPos fence) {
		Set<BlockPos> aboard = new HashSet<>(ship.getDockedBlockPositions());
		Set<BlockPos> seen = new HashSet<>(Set.of(fence));
		ArrayDeque<BlockPos> next = new ArrayDeque<>(seen);
		while (!next.isEmpty()) {
			BlockPos pos = next.removeFirst();
			if (aboard.contains(pos)) return true;
			for (Direction direction : Direction.values()) {
				BlockPos beside = pos.relative(direction);
				if (aboard.contains(beside)) return true;
				if (seen.size() < NEW_RAILING && world.getBlockState(beside).is(BlockTags.FENCES) && seen.add(beside)) next.add(beside);
			}
		}
		return false;
	}

	/** The fence a player on or beside her is looking at, if nothing else of hers is in front of it. */
	private static RelativeBlockPos aimedAt(MultiBlockShipEntity ship, Player player) {
		Vec3 eye = player.getEyePosition();
		Vec3 far = eye.add(player.getLookAngle().scale(player.blockInteractionRange()));
		int late = ship.speed() > 0 ? LATEST_CLICK : 0;
		for (int ticks = 0; ticks <= late; ticks++) {
			Vec3 since = new Vec3(ship.velocityX() * ticks, 0, ship.velocityZ() * ticks);
			Vec3 from = ship.pose().toLocalPoint(eye.add(since));
			Vec3 to = ship.pose().toLocalPoint(far.add(since));
			ShipBlock nearest = null;
			double best = Double.MAX_VALUE;
			for (ShipBlock block : ship.getBlocks()) {
				RelativeBlockPos rel = block.relativePos();
				BlockPos at = new BlockPos(rel.x(), rel.y(), rel.z());
				if (!new AABB(at).inflate(1).intersects(new AABB(from, to))) continue;
				BlockHitResult hit = block.blockState().getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).clip(from, to, at);
				if (hit == null) continue;
				double away = hit.getLocation().distanceToSqr(from);
				if (away < best) {
					best = away;
					nearest = block;
				}
			}
			if (nearest != null && nearest.blockState().is(BlockTags.FENCES)) return nearest.relativePos();
		}
		return null;
	}

	private static InteractionResult tie(ServerLevel world, MultiBlockShipEntity ship, RelativeBlockPos fence, Player player, InteractionHand hand) {
		Cleat cleat = new Cleat(world, ship, fence);
		cleat.follow(ship.pose(), ship.pose());
		if (!world.addFreshEntity(cleat)) return InteractionResult.PASS;
		CLEATS.add(cleat);
		cleat.setLeashedTo(player, true);
		player.getItemInHand(hand).consume(1, player);
		cleat.playSound(SoundEvents.LEAD_TIED);
		return InteractionResult.SUCCESS_SERVER;
	}

	/**
	 * Every tick, at sea and in port: each lead's end put where its fence is.
	 *
	 * @param now   where she lies
	 * @param drawn where to send it so that a client, which slides it there over a few ticks, draws it on the fence
	 */
	static void tend(MultiBlockShipEntity ship, ShipPose now, ShipPose drawn) {
		if (CLEATS.isEmpty()) return;
		for (Cleat cleat : List.copyOf(CLEATS)) {
			if (cleat.ship != ship) continue;
			if (!cleat.isLeashed() || !fenceStands(ship, cleat.fence)) cleat.discard();
			else cleat.follow(now, drawn);
		}
	}

	private static boolean fenceStands(MultiBlockShipEntity ship, RelativeBlockPos fence) {
		if (ship.isDocked()) {
			Vec3 at = ship.pose().toWorldPoint(new Vec3(fence.x() + 0.5, fence.y() + 0.5, fence.z() + 0.5));
			return ship.level().getBlockState(BlockPos.containing(at)).is(BlockTags.FENCES);
		}
		for (ShipBlock block : ship.getBlocks()) {
			if (block.relativePos().equals(fence)) return block.blockState().is(BlockTags.FENCES);
		}
		return false;
	}

	/** She is gone, or unloaded: every lead on her goes back to whoever holds it. */
	static void letGo(MultiBlockShipEntity ship) {
		for (Cleat cleat : List.copyOf(CLEATS)) if (cleat.ship == ship) cleat.discard();
	}

	/** The ship's end of one lead. Never saved: its lead is given back before anything is. */
	private static final class Cleat extends CopperGolem {
		private final MultiBlockShipEntity ship;
		private final RelativeBlockPos fence;
		private Vec3 last;
		private Vec3 travelled = Vec3.ZERO;

		Cleat(ServerLevel world, MultiBlockShipEntity ship, RelativeBlockPos fence) {
			super(EntityTypes.COPPER_GOLEM, world);
			this.ship = ship;
			this.fence = fence;
			this.addTag(TOWS);
			this.setNoAi(true);
			this.setNoGravity(true);
			this.setSilent(true);
			this.setInvisible(true);
			this.setPermanentlyInvulnerable(true);
			AttributeInstance scale = this.getAttribute(Attributes.SCALE);
			if (scale != null) scale.setBaseValue(SCALE);
			this.refreshDimensions();
		}

		void follow(ShipPose now, ShipPose drawn) {
			Vec3 tied = new Vec3(fence.x() + 0.5, fence.y() + TIED_AT, fence.z() + 0.5);
			Vec3 at = now.toWorldPoint(tied);
			travelled = last == null ? Vec3.ZERO : at.subtract(last);
			last = at;
			Vec3 pin = drawn.toWorldPoint(tied).subtract(this.getLeashOffset());
			if (pin.distanceToSqr(this.position()) > 1.0E-8) {
				this.setPos(pin);
				this.needsSync = true;
			}
		}

		/** Its lead and nothing else: no wandering, weathering, drowning or burning. */
		@Override
		public void tick() {
			if (this.level() instanceof ServerLevel world) Leashable.tickLeash(world, this);
		}

		@Override
		public Vec3 getKnownMovement() {
			return travelled;
		}

		@Override
		public boolean checkElasticInteractions(Entity leashHolder, Leashable.LeashData leashData) {
			return false;
		}

		/** Its one lead is the one it was made with. */
		@Override
		public boolean canBeLeashed() {
			return false;
		}

		/** Back to the hand that held it, not into the sea she has left behind. */
		@Override
		public void dropLeash() {
			if (this.getLeashHolder() instanceof Player player && player.isAlive()) {
				this.removeLeash();
				if (!player.hasInfiniteMaterials()) player.getInventory().placeItemBackInInventory(new ItemStack(Items.LEAD), Prediction.SERVER_ONLY);
			} else {
				super.dropLeash();
			}
		}

		@Override
		public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
			boolean unties = this.getLeashHolder() == player || player.getItemInHand(hand).is(Items.SHEARS);
			return unties ? super.interact(player, hand, location) : InteractionResult.PASS;
		}

		@Override
		public void onRemoval(RemovalReason reason) {
			CLEATS.remove(this);
			if (this.isLeashed()) this.dropLeash();
			super.onRemoval(reason);
		}

		@Override
		public boolean shouldBeSaved() {
			return false;
		}

		@Override
		public boolean isPushable() {
			return false;
		}

		@Override
		public boolean canBeHitByProjectile() {
			return false;
		}
	}
}

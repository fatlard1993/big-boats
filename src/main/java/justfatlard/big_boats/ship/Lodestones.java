package justfatlard.big_boats.ship;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.util.Land;
import justfatlard.big_boats.util.RelativeBlockPos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/**
 * Where the lodestones built into ships are, so a compass linked to one follows her. The game keeps
 * only the spot a compass was linked at and blanks it once no lodestone is there, which is the
 * moment she casts off.
 *
 * <p>A lodestone is known by its ship and its place on her, so it is the same one at every mooring.
 * A compass is matched to it by a spot it was lifted from, and from then on carries its name, since
 * at sea it moves too often for every spot to be kept.
 */
public final class Lodestones extends SavedData {
	/** Moorings remembered for each lodestone, for a compass left in a chest while she sailed on. */
	private static final int MOORINGS = 64;
	private static final String STAMP = "big_boats_lodestone";

	/** @param standing a block in the world, docked, and not a spot on a ship at sea */
	private record Place(GlobalPos at, boolean standing) {
		static final Codec<Place> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			GlobalPos.CODEC.fieldOf("at").forGetter(Place::at),
			Codec.BOOL.fieldOf("standing").forGetter(Place::standing)
		).apply(instance, Place::new));
	}

	private record Mooring(GlobalPos at, String stone) {
		static final Codec<Mooring> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			GlobalPos.CODEC.fieldOf("at").forGetter(Mooring::at),
			Codec.STRING.fieldOf("stone").forGetter(Mooring::stone)
		).apply(instance, Mooring::new));
	}

	/** What a compass that has been matched carries: its lodestone, and the spot it was last pointed at. */
	private record Stamp(String stone, GlobalPos at) {
		static final Codec<Stamp> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.STRING.fieldOf("stone").forGetter(Stamp::stone),
			GlobalPos.CODEC.fieldOf("at").forGetter(Stamp::at)
		).apply(instance, Stamp::new));
	}

	private static final Codec<Lodestones> CODEC = RecordCodecBuilder.create(instance -> instance.group(
		Codec.unboundedMap(Codec.STRING, Place.CODEC).fieldOf("now").forGetter(l -> l.now),
		Mooring.CODEC.listOf().fieldOf("left").forGetter(l -> l.left.entrySet().stream().map(e -> new Mooring(e.getKey(), e.getValue())).toList())
	).apply(instance, Lodestones::new));
	private static final SavedDataType<Lodestones> TYPE = new SavedDataType<>(BigBoats.id("lodestones"), Lodestones::new, CODEC, DataFixTypes.LEVEL);

	private final Map<String, Place> now;
	/** The spots each was lifted from, oldest first. */
	private final Map<GlobalPos, String> left = new LinkedHashMap<>();

	private Lodestones() {
		this(Map.of(), List.of());
	}

	private Lodestones(Map<String, Place> now, List<Mooring> left) {
		this.now = new HashMap<>(now);
		for (Mooring mooring : left) this.left.put(mooring.at(), mooring.stone());
	}

	private static Lodestones of(MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	private static String name(UUID ship, RelativeBlockPos on) {
		return ship + "/" + on.x() + "," + on.y() + "," + on.z();
	}

	/** Taken aboard as she casts off. */
	static void lifted(ServerLevel level, UUID ship, RelativeBlockPos on, BlockPos from) {
		Lodestones stones = of(level.getServer());
		String stone = name(ship, on);
		GlobalPos at = GlobalPos.of(level.dimension(), from.immutable());
		stones.now.put(stone, new Place(at, false));
		stones.left.remove(at);
		stones.left.put(at, stone);
		int over = (int) stones.left.values().stream().filter(stone::equals).count() - MOORINGS;
		for (var each = stones.left.values().iterator(); over > 0 && each.hasNext(); ) {
			if (!each.next().equals(stone)) continue;
			each.remove();
			over--;
		}
		stones.setDirty();
	}

	/** Set down as she docks. */
	static void laid(ServerLevel level, UUID ship, RelativeBlockPos on, BlockPos to) {
		of(level.getServer()).put(name(ship, on), new Place(GlobalPos.of(level.dimension(), to.immutable()), true));
	}

	/** Handed back as an item, with no room for it where she docked. */
	static void lost(ServerLevel level, UUID ship, RelativeBlockPos on) {
		Lodestones stones = of(level.getServer());
		String stone = name(ship, on);
		stones.now.remove(stone);
		stones.left.values().removeIf(stone::equals);
		stones.setDirty();
	}

	/** Where hers are while she sails, asked once a second. */
	static void sailing(ServerLevel level, UUID ship, List<ShipBlock> blocks, ShipPose pose) {
		for (ShipBlock block : blocks) {
			if (!block.blockState().is(Blocks.LODESTONE)) continue;
			BlockPos at = BlockPos.containing(pose.toWorld(block.relativePos()).add(0.5, 0.5, 0.5));
			of(level.getServer()).put(name(ship, block.relativePos()), new Place(GlobalPos.of(level.dimension(), at), false));
		}
	}

	private void put(String stone, Place place) {
		if (!place.equals(this.now.put(stone, place))) this.setDirty();
	}

	/**
	 * Points a compass at the lodestone it is linked to, wherever that has got to; asked before the
	 * game looks whether one is still there, and leaves alone a compass linked to any other.
	 */
	public static void follow(ItemStack compass, ServerLevel level) {
		LodestoneTracker tracker = compass.get(DataComponents.LODESTONE_TRACKER);
		if (tracker == null) return;
		Stamp stamp = stamp(compass);
		GlobalPos target = tracker.target().orElse(null);
		if (stamp != null && !stamp.at().equals(target)) {
			// Linked again since, or blanked with the lodestone broken ashore.
			unstamp(compass);
			stamp = null;
		}
		if (target == null) return;
		Lodestones stones = of(level.getServer());
		String stone;
		if (stamp != null) {
			stone = stamp.stone();
		} else {
			if (!tracker.tracked()) return;
			stone = stones.left.get(target);
			// Another lodestone stands there now, and it is that one this may be linked to.
			if (stone == null || standsAt(level.getServer(), target)) return;
		}
		Place place = stones.now.get(stone);
		if (place == null) {
			unstamp(compass);
			compass.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(Optional.empty(), true));
			return;
		}
		// Untracked at sea, or the game would look for a block there and blank it.
		LodestoneTracker next = new LodestoneTracker(Optional.of(place.at()), place.standing());
		if (next.equals(tracker) && stamp != null) return;
		compass.set(DataComponents.LODESTONE_TRACKER, next);
		CompoundTag tag = compass.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
		tag.put(STAMP, Stamp.CODEC.encodeStart(NbtOps.INSTANCE, new Stamp(stone, place.at())).getOrThrow());
		compass.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
	}

	private static boolean standsAt(MinecraftServer server, GlobalPos at) {
		ServerLevel there = server.getLevel(at.dimension());
		return there != null && Land.here(there, at.pos()) && there.getBlockState(at.pos()).is(Blocks.LODESTONE);
	}

	private static @Nullable Stamp stamp(ItemStack compass) {
		CustomData data = compass.get(DataComponents.CUSTOM_DATA);
		if (data == null) return null;
		var kept = data.copyTag().get(STAMP);
		return kept == null ? null : Stamp.CODEC.parse(NbtOps.INSTANCE, kept).result().orElse(null);
	}

	private static void unstamp(ItemStack compass) {
		CustomData data = compass.get(DataComponents.CUSTOM_DATA);
		if (data == null) return;
		CompoundTag tag = data.copyTag();
		tag.remove(STAMP);
		if (tag.isEmpty()) compass.remove(DataComponents.CUSTOM_DATA);
		else compass.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
	}
}

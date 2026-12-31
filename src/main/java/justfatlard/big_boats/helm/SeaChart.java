package justfatlard.big_boats.helm;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.Set;
import justfatlard.big_boats.util.Land;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

/**
 * What one ship knows of the sea at her height: a cell four blocks across is clear, blocked, or not yet
 * seen and guessed at. What she has seen she remembers after it is out of sight, so she does not turn
 * back into a bay she has just come out of.
 */
final class SeaChart {
	static final int CELL = 4;
	/** How long a sighting stands before it is looked at again, if it is in sight. */
	private static final int STALE = 40;
	/** Cells read, and biomes asked for, in one tick between everything planned on this chart. */
	private static final int READS = 1500;
	private static final int BIOME_COSTS = 12;

	private static final byte CLEAR = 1, BLOCKED = 2;

	private final Level level;
	private final int bottom, top;
	private final Long2ByteOpenHashMap seen = new Long2ByteOpenHashMap();
	private final Long2LongOpenHashMap seenAt = new Long2LongOpenHashMap();
	/** Whether the generator would put water there, by 16-block squares: 1 it would, 2 it would not. */
	private final Long2ByteOpenHashMap guessed = new Long2ByteOpenHashMap();
	private int left;

	SeaChart(Level level, Hull hull) {
		this.level = level;
		this.bottom = hull.bottom();
		this.top = hull.top();
	}

	static long cellAt(double x, double z) {
		return BlockPos.asLong(Math.floorDiv((int) Math.floor(x), CELL), 0, Math.floorDiv((int) Math.floor(z), CELL));
	}

	static int x(long cell) {
		return BlockPos.getX(cell);
	}

	static int z(long cell) {
		return BlockPos.getZ(cell);
	}

	static double middle(int cell) {
		return cell * CELL + CELL / 2.0 - 0.5;
	}

	boolean covers(Hull hull) {
		return this.bottom == hull.bottom() && this.top == hull.top();
	}

	void newTick() {
		this.left = READS;
	}

	boolean mayRead() {
		return this.left > 0;
	}

	void spend() {
		this.left--;
	}

	private byte look(long cell) {
		int x = x(cell) * CELL, z = z(cell) * CELL;
		byte known = this.seen.get(cell);
		long now = this.level.getGameTime();
		if (known != 0 && now - this.seenAt.get(cell) < STALE) return known;
		if (!Land.here(this.level, new BlockPos(x, this.bottom, z))) return known;
		this.left--;
		byte found = CLEAR;
		for (int dx = 0; dx < CELL && found == CLEAR; dx++) {
			for (int dz = 0; dz < CELL; dz++) {
				if (!Lookout.columnClear(this.level, x + dx, z + dz, this.bottom, this.top, Set.of())) {
					found = BLOCKED;
					break;
				}
			}
		}
		this.seen.put(cell, found);
		this.seenAt.put(cell, now);
		return found;
	}

	/** What a block of this cell costs to sail with this much room kept round her, 1 for known clear water; negative for no way through. */
	double toll(long cell, double room) {
		byte here = this.look(cell);
		if (here == BLOCKED) return -1;
		int reach = (int) Math.ceil((room + CELL / 2.0) / CELL) - 1;
		for (int dx = -reach; dx <= reach; dx++) {
			for (int dz = -reach; dz <= reach; dz++) {
				double nearX = Math.max(0, Math.abs(dx) * CELL - CELL / 2.0), nearZ = Math.max(0, Math.abs(dz) * CELL - CELL / 2.0);
				if (nearX * nearX + nearZ * nearZ >= room * room) continue;
				if (this.look(BlockPos.asLong(x(cell) + dx, 0, z(cell) + dz)) == BLOCKED) return -1;
			}
		}
		if (here == CLEAR) return 1;
		return this.waterGuessed(cell) ? 1.1 : 6;
	}

	private boolean waterGuessed(long cell) {
		int x = Math.floorDiv(x(cell) * CELL, 16), z = Math.floorDiv(z(cell) * CELL, 16);
		long square = BlockPos.asLong(x, 0, z);
		byte guess = this.guessed.get(square);
		if (guess == 0) {
			this.left -= BIOME_COSTS;
			var biome = this.level.getUncachedBiome((x * 16 + 8) >> 2, this.bottom >> 2, (z * 16 + 8) >> 2);
			guess = (byte) (isWater(biome) ? 1 : 2);
			this.guessed.put(square, guess);
		}
		return guess == 1;
	}

	private static boolean isWater(net.minecraft.core.Holder<Biome> biome) {
		return biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER);
	}
}

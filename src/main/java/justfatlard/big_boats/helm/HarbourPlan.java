package justfatlard.big_boats.helm;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipPose;
import justfatlard.big_boats.util.Land;
import justfatlard.big_boats.util.ShipBlockUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * How a ship works her way between a mooring and water open enough to turn in: straight ahead, straight
 * astern and quarter turns, a block at a time, every pose of it tried against what is really there. The
 * way in is the way out sailed backwards, so one search from the berth serves both.
 *
 * <p>Worked out a slice a tick ({@link #work}), since a large hull has thousands of cells to try.
 */
final class HarbourPlan {
	enum Status { WORKING, FOUND, NONE }

	/** A pose on the way, its yaw in quarter turns. */
	record Node(int x, int z, int quarter) {
		ShipPose pose(double y) {
			return new ShipPose(this.x, y, this.z, yawOf(this.quarter));
		}
	}

	private static final int COLUMNS_A_TICK = 6000;
	private static final int CELLS_A_TICK = 400_000;
	private static final int LARGEST = 128;
	/** Poses tried through each quarter turn, nine degrees apart. */
	private static final int TURN_CHECKS = 9;
	/** Open water has this much to spare round her turning circle. */
	private static final int ROOM = 5;
	/** A quarter turn is worth going this many blocks to avoid. */
	private static final float TURN_COST = 8;

	private final Level level;
	private final Hull hull;
	private final Node start;
	private final Set<BlockPos> ignored;
	private final int size, west, north, height;
	private final long[] solid;
	private final int[][] cells = new int[4][];
	private final int[][][] turning = new int[4][][];
	private final int[] stepX = new int[4], stepZ = new int[4];

	private int columns;
	private int[] crowded;
	private boolean unseen;
	private PriorityQueue<long[]> queue;
	private float[] cost;
	private int[] from;
	private Status status = Status.WORKING;
	private List<Node> way = List.of();

	/** From this pose, which must be on the square, to open water, for a ship of this shape and whatever stands there. */
	HarbourPlan(MultiBlockShipEntity ship, ShipPose mooring) {
		this.level = ship.level();
		this.hull = Hull.of(ship, mooring.helmY());
		this.start = new Node((int) Math.round(mooring.helmX()), (int) Math.round(mooring.helmZ()), quarterOf(mooring.yawRadians()));
		this.ignored = ship.isDocked() ? new HashSet<>(ship.getDockedBlockPositions()) : Set.of();
		int half = Math.min(LARGEST, Math.max(40, (int) (2 * this.hull.turning()) + 28));
		this.size = 2 * half + 1;
		this.west = this.start.x() - half;
		this.north = this.start.z() - half;
		this.height = this.hull.top() - this.hull.bottom() + 1;
		this.solid = new long[(int) (((long) this.size * this.size * this.height + 63) >> 6)];
		for (int quarter = 0; quarter < 4; quarter++) {
			this.cells[quarter] = this.cellsAt(ship, mooring.helmY(), yawOf(quarter));
			this.turning[quarter] = new int[TURN_CHECKS][];
			for (int i = 0; i < TURN_CHECKS; i++) {
				this.turning[quarter][i] = this.cellsAt(ship, mooring.helmY(), yawOf(quarter) + (float) ((i + 0.5) * Math.PI / 2 / TURN_CHECKS));
			}
			this.stepX[quarter] = (int) Math.round(Hull.headingX(ship, yawOf(quarter)));
			this.stepZ[quarter] = (int) Math.round(Hull.headingZ(ship, yawOf(quarter)));
		}
	}

	static float yawOf(int quarter) {
		return (float) Math.toRadians(net.minecraft.util.Mth.wrapDegrees(90F * quarter));
	}

	static int quarterOf(float yawRadians) {
		return Math.floorMod(Math.round(ShipBlockUtils.snappedRotation((float) Math.toDegrees(yawRadians)).yawDegrees() / 90F), 4);
	}

	/** Every cell the hull is in at this heading, as offsets into the chart from the helm's column. */
	private int[] cellsAt(MultiBlockShipEntity ship, double helmY, float yaw) {
		LongSet at = ship.hullAt(new ShipPose(0, helmY, 0, yaw));
		int[] out = new int[at.size() * 3];
		int i = 0;
		for (LongIterator it = at.iterator(); it.hasNext(); ) {
			long cell = it.nextLong();
			out[i++] = BlockPos.getX(cell);
			out[i++] = BlockPos.getY(cell) - this.hull.bottom();
			out[i++] = BlockPos.getZ(cell);
		}
		return out;
	}

	Status status() {
		return this.status;
	}

	/** From the mooring outward to open water, the mooring first; empty until found. */
	List<Node> wayOut() {
		return this.way;
	}

	/** Whether some of the harbour was not loaded, so finding no way may only mean not having seen it. */
	boolean unseen() {
		return this.unseen;
	}

	Status work() {
		if (this.status != Status.WORKING) return this.status;
		if (this.columns < this.size * this.size) {
			this.chart();
			return this.status;
		}
		if (this.queue == null) this.open();
		this.search();
		return this.status;
	}

	private void chart() {
		int until = Math.min(this.size * this.size, this.columns + COLUMNS_A_TICK);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (; this.columns < until; this.columns++) {
			int dx = this.columns % this.size, dz = this.columns / this.size;
			int x = this.west + dx, z = this.north + dz;
			pos.set(x, this.hull.bottom(), z);
			if (!Land.here(this.level, pos)) {
				this.unseen = true;
				for (int y = 0; y < this.height; y++) this.mark(dx, y, dz);
				continue;
			}
			if (Lookout.columnClear(this.level, x, z, this.hull.bottom(), this.hull.top(), this.ignored)) continue;
			for (int y = 0; y < this.height; y++) {
				pos.setY(this.hull.bottom() + y);
				if (!Lookout.passable(this.level.getBlockState(pos)) && !this.ignored.contains(pos)) this.mark(dx, y, dz);
			}
		}
	}

	private int bit(int dx, int y, int dz) {
		return (dz * this.size + dx) * this.height + y;
	}

	private void mark(int dx, int y, int dz) {
		int bit = this.bit(dx, y, dz);
		this.solid[bit >> 6] |= 1L << (bit & 63);
	}

	private boolean isSolid(int dx, int y, int dz) {
		if (dx < 0 || dz < 0 || dx >= this.size || dz >= this.size) return true;
		if (y < 0 || y >= this.height) return false;
		int bit = this.bit(dx, y, dz);
		return (this.solid[bit >> 6] & 1L << (bit & 63)) != 0;
	}

	private void open() {
		// Running totals of columns with anything in them, so any square is asked about in four reads.
		this.crowded = new int[(this.size + 1) * (this.size + 1)];
		for (int dz = 0; dz < this.size; dz++) {
			for (int dx = 0; dx < this.size; dx++) {
				int any = 0;
				for (int y = 0; y < this.height && any == 0; y++) if (this.isSolid(dx, y, dz)) any = 1;
				this.crowded[(dz + 1) * (this.size + 1) + dx + 1] = any + this.crowded[dz * (this.size + 1) + dx + 1]
					+ this.crowded[(dz + 1) * (this.size + 1) + dx] - this.crowded[dz * (this.size + 1) + dx];
			}
		}
		this.cost = new float[this.size * this.size * 4];
		java.util.Arrays.fill(this.cost, Float.MAX_VALUE);
		this.from = new int[this.cost.length];
		this.queue = new PriorityQueue<>((a, b) -> Long.compare(a[0], b[0]));
		int first = this.index(this.start.x() - this.west, this.start.z() - this.north, this.start.quarter());
		if (!this.fits(this.cells[this.start.quarter()], this.start.x() - this.west, this.start.z() - this.north)) {
			this.status = Status.NONE;
			return;
		}
		this.cost[first] = 0;
		this.from[first] = -1;
		this.queue.add(new long[] {0, first});
	}

	private int index(int dx, int dz, int quarter) {
		return (dz * this.size + dx) * 4 + quarter;
	}

	private int read;

	private boolean fits(int[] hullCells, int dx, int dz) {
		for (int i = 0; i < hullCells.length; i += 3) {
			if (this.isSolid(dx + hullCells[i], hullCells[i + 1], dz + hullCells[i + 2])) {
				this.read += i / 3 + 1;
				return false;
			}
		}
		this.read += hullCells.length / 3;
		return true;
	}

	private boolean roomToTurn(int dx, int dz) {
		int reach = (int) Math.ceil(this.hull.turning()) + ROOM;
		int left = dx - reach, right = dx + reach + 1, up = dz - reach, down = dz + reach + 1;
		if (left < 0 || up < 0 || right > this.size || down > this.size) return false;
		int row = this.size + 1;
		return this.crowded[down * row + right] - this.crowded[up * row + right] - this.crowded[down * row + left] + this.crowded[up * row + left] == 0;
	}

	private void search() {
		this.read = 0;
		while (this.status == Status.WORKING && this.read < CELLS_A_TICK) {
			long[] next = this.queue.poll();
			if (next == null) {
				this.status = Status.NONE;
				return;
			}
			int at = (int) next[1];
			float spent = this.cost[at];
			if (next[0] > (long) (spent * 16)) continue;
			int quarter = at & 3, dx = (at >> 2) % this.size, dz = (at >> 2) / this.size;
			this.read++;
			if (this.roomToTurn(dx, dz)) {
				this.trace(at);
				return;
			}
			for (int way = -1; way <= 1; way += 2) {
				int nx = dx + way * this.stepX[quarter], nz = dz + way * this.stepZ[quarter];
				if (nx >= 0 && nz >= 0 && nx < this.size && nz < this.size) this.reach(at, spent + 1, nx, nz, quarter, null);
				int turned = quarter + way & 3;
				this.reach(at, spent + TURN_COST, dx, dz, turned, this.turning[way > 0 ? quarter : turned]);
			}
		}
	}

	private void reach(int at, float spent, int dx, int dz, int quarter, int @Nullable [][] through) {
		int to = this.index(dx, dz, quarter);
		if (this.cost[to] <= spent || !this.fits(this.cells[quarter], dx, dz)) return;
		if (through != null) for (int[] turned : through) if (!this.fits(turned, dx, dz)) return;
		this.cost[to] = spent;
		this.from[to] = at;
		this.queue.add(new long[] {(long) (spent * 16), to});
	}

	private void trace(int at) {
		List<Node> found = new ArrayList<>();
		for (int i = at; i >= 0; i = this.from[i]) {
			found.add(new Node(this.west + (i >> 2) % this.size, this.north + (i >> 2) / this.size, i & 3));
		}
		Collections.reverse(found);
		this.way = List.copyOf(found);
		this.status = Status.FOUND;
	}
}

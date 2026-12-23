package justfatlard.big_boats.helm;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A course across open water, from one point to within reach of another, on a grid of
 * {@link SeaChart#CELL} blocks. Ground not loaded is guessed at from the biome the world generator would
 * put there and sailed for at a price, so the course is only ever as good as what has been seen: whoever
 * follows it asks for another when what comes into view is in the way.
 */
final class SeaPlan {
	enum Status { WORKING, FOUND, NONE }

	private static final int MOST_NODES = 150_000;
	private static final double DIAGONAL = Math.sqrt(2);

	private final SeaChart chart;
	private final double room;
	private final Vec3 to;
	private final double within;
	private final long start;
	private final Long2DoubleOpenHashMap cost = new Long2DoubleOpenHashMap();
	private final Long2LongOpenHashMap from = new Long2LongOpenHashMap();
	private final PriorityQueue<Open> queue = new PriorityQueue<>((a, b) -> Double.compare(a.total, b.total));
	private Status status = Status.WORKING;
	private List<Vec3> course = List.of();

	private record Open(double total, double spent, long cell) {}

	/** @param room blocks to keep clear on every side of her helm */
	SeaPlan(SeaChart chart, Vec3 start, Vec3 to, double within, double room) {
		this.chart = chart;
		this.room = room;
		this.to = to;
		this.within = Math.max(within, SeaChart.CELL * 0.75);
		this.start = SeaChart.cellAt(start.x, start.z);
		this.cost.defaultReturnValue(Double.MAX_VALUE);
		this.cost.put(this.start, 0);
		this.queue.add(new Open(this.guess(this.start), 0, this.start));
	}

	double room() {
		return this.room;
	}

	Vec3 to() {
		return this.to;
	}

	List<Vec3> course() {
		return this.course;
	}

	private double guess(long cell) {
		double dx = Math.abs(SeaChart.middle(SeaChart.x(cell)) - this.to.x), dz = Math.abs(SeaChart.middle(SeaChart.z(cell)) - this.to.z);
		return Math.max(0, (Math.max(dx, dz) + (DIAGONAL - 1) * Math.min(dx, dz) - this.within) * 1.001);
	}

	private boolean arrived(long cell) {
		return Math.hypot(SeaChart.middle(SeaChart.x(cell)) - this.to.x, SeaChart.middle(SeaChart.z(cell)) - this.to.z) <= this.within;
	}

	/** Goes on with it until the chart has done its reading for this tick. */
	Status work() {
		while (this.status == Status.WORKING && this.chart.mayRead()) {
			Open next = this.queue.poll();
			if (next == null || this.cost.size() > MOST_NODES) {
				this.status = Status.NONE;
				break;
			}
			if (next.spent > this.cost.get(next.cell)) continue;
			this.chart.spend();
			if (this.arrived(next.cell)) {
				this.trace(next.cell);
				break;
			}
			int x = SeaChart.x(next.cell), z = SeaChart.z(next.cell);
			for (int dx = -1; dx <= 1; dx++) {
				for (int dz = -1; dz <= 1; dz++) {
					if (dx == 0 && dz == 0) continue;
					long to = BlockPos.asLong(x + dx, 0, z + dz);
					double toll = this.chart.toll(to, this.room);
					// Where she lies now may be tighter than the course asks: she is let out of it.
					if (toll < 0 && Math.max(Math.abs(x + dx - SeaChart.x(this.start)), Math.abs(z + dz - SeaChart.z(this.start))) <= 1
							&& this.chart.toll(to, 0) >= 0) toll = 4;
					if (toll < 0) continue;
					double spent = next.spent + toll * SeaChart.CELL * (dx != 0 && dz != 0 ? DIAGONAL : 1);
					if (spent >= this.cost.get(to)) continue;
					this.cost.put(to, spent);
					this.from.put(to, next.cell);
					this.queue.add(new Open(spent + this.guess(to), spent, to));
				}
			}
		}
		return this.status;
	}

	private void trace(long end) {
		List<Vec3> found = new ArrayList<>();
		for (long cell = end; cell != this.start; cell = this.from.get(cell)) {
			found.add(new Vec3(SeaChart.middle(SeaChart.x(cell)), 0, SeaChart.middle(SeaChart.z(cell))));
		}
		Collections.reverse(found);
		if (Math.hypot(SeaChart.middle(SeaChart.x(end)) - this.to.x, SeaChart.middle(SeaChart.z(end)) - this.to.z) <= SeaChart.CELL
				&& this.within <= SeaChart.CELL) found.add(this.to);
		this.course = List.copyOf(found);
		this.status = Status.FOUND;
	}

	/** Whether the straight line between two points keeps to water she has room in. */
	static boolean straight(SeaChart chart, double room, Vec3 a, @Nullable Vec3 b) {
		if (b == null) return false;
		double length = Math.hypot(b.x - a.x, b.z - a.z);
		int steps = (int) Math.ceil(length / 2);
		for (int i = 1; i <= steps; i++) {
			double t = (double) i / steps;
			double toll = chart.toll(SeaChart.cellAt(a.x + (b.x - a.x) * t, a.z + (b.z - a.z) * t), room);
			if (toll < 0 || toll > 2) return false;
		}
		return true;
	}
}

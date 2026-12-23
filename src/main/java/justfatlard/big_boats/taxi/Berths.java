package justfatlard.big_boats.taxi;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.ship.ShipPose;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/** The named places a ship can be sailed to: where a helm lay, and which way she pointed, when somebody named it. */
public final class Berths extends SavedData {
	public static final int LONGEST_NAME = 48;

	/** @param yaw as {@link ShipPose}'s, in degrees and on the square */
	public record Berth(String name, GlobalPos helm, float yaw, UUID owner, String ownerName) {
		static final Codec<Berth> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.STRING.fieldOf("name").forGetter(Berth::name),
			GlobalPos.CODEC.fieldOf("helm").forGetter(Berth::helm),
			Codec.FLOAT.fieldOf("yaw").forGetter(Berth::yaw),
			UUIDUtil.CODEC.fieldOf("owner").forGetter(Berth::owner),
			Codec.STRING.fieldOf("owner_name").forGetter(Berth::ownerName)
		).apply(instance, Berth::new));

		ShipPose pose(double y) {
			BlockPos at = this.helm.pos();
			return new ShipPose(at.getX(), y, at.getZ(), (float) Math.toRadians(this.yaw));
		}
	}

	private static final Codec<Berths> CODEC = Berth.CODEC.listOf().xmap(Berths::new, berths -> List.copyOf(berths.all));
	private static final SavedDataType<Berths> TYPE = new SavedDataType<>(BigBoats.id("berths"), Berths::new, CODEC, DataFixTypes.LEVEL);

	private final List<Berth> all;

	private Berths() {
		this(List.of());
	}

	private Berths(List<Berth> all) {
		this.all = new ArrayList<>(all);
	}

	public static Berths of(MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	public List<Berth> all() {
		return List.copyOf(this.all);
	}

	/** By name, whatever its case. */
	public @Nullable Berth find(String name) {
		for (Berth berth : this.all) if (berth.name().equalsIgnoreCase(name.strip())) return berth;
		return null;
	}

	/** Names a berth, in place of any of that name. */
	public void set(Berth berth) {
		this.remove(berth.name());
		this.all.add(berth);
		this.setDirty();
	}

	public boolean remove(String name) {
		boolean removed = this.all.removeIf(berth -> berth.name().equalsIgnoreCase(name.strip()));
		if (removed) this.setDirty();
		return removed;
	}
}

package justfatlard.big_boats.fleet;

import java.util.List;
import java.util.Map;
import justfatlard.pvp_dimensions.api.GameRun;
import justfatlard.pvp_dimensions.api.Setting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What another mod adds to a {@link FleetBattle}: settings of its own, pieces of the ships and part of
 * the kit. Its shots reach the ships through {@link Broadside}.
 *
 * <pre>{@code
 * "entrypoints": { "big-boats-fleet-battle": ["com.example.mymod.MyFitting"] }
 * }</pre>
 *
 * <p>Made while mods are starting, and only where PvP Dimensions is installed: leave blocks and items
 * alone until a battle asks for them.
 */
public interface FleetFitting {
	String ENTRYPOINT = "big-boats-fleet-battle";

	/**
	 * Shown after the battle's own on the preset's Game tab. They are settings of Big Boats' game, so each
	 * key is {@code big-boats-justfatlard:<your mod>_<name>}: PvP Dimensions leaves out any other.
	 */
	default List<Setting> settings() {
		return List.of();
	}

	/**
	 * A ship as drawn, before she is laid and christened: {@code hull} is every block of hers by its
	 * offset from the helm, to change as it likes. The helm stays whatever is put there. A block swapped
	 * for another keeps her within what her helm can hold; many added would not.
	 */
	default void fitOut(GameRun run, Hulls.Kind kind, Direction ahead, Map<BlockPos, BlockState> hull) {}

	/** Handed to a sailor after the battle's own kit, each time they come aboard. */
	default void equip(GameRun run, ServerPlayer player) {}
}

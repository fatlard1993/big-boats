package justfatlard.big_boats.gametest;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import justfatlard.pandorical.gametest.Pictures;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.Level;

/** Where nobody has been yet, the pilot's chart takes for sea what the world will make sea, and nothing else. */
public final class GuessesTheSea implements FabricClientGameTest {
	private static final int SEA = 62, ASKED = 400, APART = 12;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = Pictures.world(context, 20270102L)) {
			world.getServer().runOnServer(s -> compare(s.overworld()));
		}
	}

	private static void compare(ServerLevel level) {
		int sea = 0, land = 0, wrong = 0;
		String first = "";
		try {
			Class<?> hull = Class.forName("justfatlard.big_boats.helm.Hull"), chart = Class.forName("justfatlard.big_boats.helm.SeaChart");
			Constructor<?> hulls = open(hull.getDeclaredConstructor(double.class, double.class, int.class, int.class));
			Constructor<?> charts = open(chart.getDeclaredConstructor(Level.class, hull));
			Object drawn = charts.newInstance(level, hulls.newInstance(5.0, 3.0, SEA, SEA + 5));
			Method tick = open(chart.getDeclaredMethod("newTick")), cellAt = open(chart.getDeclaredMethod("cellAt", double.class, double.class));
			Method toll = open(chart.getDeclaredMethod("toll", long.class, double.class));
			var source = level.getChunkSource();
			var truth = source.getGenerator().getBiomeSource().createUncachedResolver(source.randomState());
			for (int i = 0; i < ASKED; i++) {
				// Well away from where the player stands, where no land is made.
				int x = (200 + i % 20 * APART) * 16 + 8, z = (200 + i / 20 * APART) * 16 + 8;
				Quay.check(source.getChunkNow(x >> 4, z >> 4) == null, "the land at " + x + ", " + z + " is made already, so this shows nothing");
				var biome = truth.getNoiseBiome(x >> 2, SEA >> 2, z >> 2);
				boolean isSea = biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER);
				tick.invoke(drawn);
				boolean guessed = (double) toll.invoke(drawn, cellAt.invoke(null, (double) x, (double) z), 4.0) < 2;
				if (isSea) sea++;
				else land++;
				if (guessed != isSea) {
					wrong++;
					if (first.isEmpty()) first = x + ", " + z + " is " + biome.getRegisteredName();
				}
			}
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
		System.out.println("[big-boats test] the chart was asked about " + sea + " squares of sea and " + land + " of land, and was wrong about " + wrong);
		Quay.check(sea >= 40 && land >= 40, "only " + sea + " squares of sea and " + land + " of land, too few to show anything");
		// The game blurs where one place ends and the next begins, so a square on a shore may fall either way.
		Quay.check(wrong <= ASKED / 25, "the chart guesses wrong about " + wrong + " of " + ASKED + " squares nobody has seen: " + first);
	}

	private static <T extends java.lang.reflect.AccessibleObject> T open(T member) {
		member.setAccessible(true);
		return member;
	}
}

package justfatlard.big_boats.mixin;

import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The numbers a menu last sent its player, an anvil's price among them. One that has not changed since is never sent again. */
@Mixin(AbstractContainerMenu.class)
public interface SentDataAccessor {
	@Accessor("remoteDataSlots")
	IntList bigBoats$sentData();
}

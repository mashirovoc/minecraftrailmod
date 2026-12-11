package msr3.railmod.lift;

import net.minecraft.world.level.block.Block;

/** A floor of a lift: those in one column are its stops. Stand on one and jump to go up, sneak to go down. */
public final class ElevatorBlock extends Block {
	public ElevatorBlock(Properties properties) {
		super(properties);
	}
}

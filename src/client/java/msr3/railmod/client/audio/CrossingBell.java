package msr3.railmod.client.audio;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

/** One stroke of a level crossing's bell. */
public final class CrossingBell {
	private static final double HEARD = 80;

	private CrossingBell() {
	}

	public static void ring(Vec3 at) {
		Minecraft.getInstance().getSoundManager().play(
				CarSound.at(at, SoundEvents.NOTE_BLOCK_BELL.value(), null, 1, 1.3f).heardUpTo(HEARD));
	}
}

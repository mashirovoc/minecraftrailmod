package msr3.railmod.client.audio;

/**
 * How every sound of the mod fades with distance. All new sounds (level crossings and so
 * on) go through this: pick a range and multiply the volume by gain() each tick, with
 * the game's own attenuation turned off (it cannot place stereo files).
 */
public final class Falloff {
	/** Metres at which a sound becomes silent. */
	public static final double DOORS = 32;
	public static final double RUNNING = 64;
	public static final double HORN = 192;
	/** Within this distance a sound is at full volume. */
	private static final double FULL = 6;

	private Falloff() {
	}

	public static double gain(double distance, double range) {
		if (distance <= FULL) {
			return 1;
		}
		// as in the air: the further the quieter, by half the pressure at each doubling of distance (as far as it is
		// heard at all), eased to nothing at the range; a little less steep than that, to be heard from afar
		double inverse = Math.pow(FULL / distance, 0.8);
		double fade = 1 - Math.pow((distance - FULL) / (range - FULL), 2);
		return Math.max(0, inverse * fade);
	}
}

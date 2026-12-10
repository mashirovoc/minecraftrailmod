package msr3.railmod.road;

/** Road signals run a fixed one-minute cycle from the world's time: group 0 and group 1 take turns. */
public final class Signals {
	public enum Colour {
		GREEN, YELLOW, RED
	}

	public static Colour colour(int group, long ticks) {
		long second = Math.floorMod(ticks / 20 - (group == 0 ? 0 : 30), 60L);
		return second < 25 ? Colour.GREEN : second < 28 ? Colour.YELLOW : Colour.RED;
	}

	private Signals() {
	}
}

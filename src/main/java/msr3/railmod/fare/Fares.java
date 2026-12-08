package msr3.railmod.fare;

/** Fare from the straight distance between the entry and exit gates. */
public final class Fares {
	private Fares() {
	}

	/** first, plus step for every full stepMeters travelled. */
	public static int fare(double metres, int first, int step, int stepMeters) {
		return first + step * (int) (Math.max(0, metres) / stepMeters);
	}
}

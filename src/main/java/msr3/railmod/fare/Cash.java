package msr3.railmod.fare;

/** Paying with notes and coins: which to take and what change to give. */
public final class Cash {
	/** Largest first. */
	public static final int[] VALUES = {10000, 5000, 1000, 500, 100, 50, 10, 5, 1};

	/** Pieces by index of VALUES. */
	public record Payment(int[] taken, int[] change) {
	}

	private Cash() {
	}

	public static int total(int[] pieces) {
		int total = 0;
		for (int i = 0; i < VALUES.length; i++) {
			total += pieces[i] * VALUES[i];
		}
		return total;
	}

	/** The fewest pieces making the amount. */
	public static int[] split(int amount) {
		int[] pieces = new int[VALUES.length];
		for (int i = 0; i < VALUES.length; i++) {
			pieces[i] = amount / VALUES[i];
			amount %= VALUES[i];
		}
		return pieces;
	}

	/**
	 * Takes small pieces first until the amount is covered, then drops any that turned out
	 * not to be needed. Null if there is not enough.
	 */
	public static Payment pay(int[] have, int amount) {
		if (amount < 0 || total(have) < amount) {
			return null;
		}
		int[] taken = new int[VALUES.length];
		int sum = 0;
		for (int i = VALUES.length - 1; i >= 0 && sum < amount; i--) {
			while (taken[i] < have[i] && sum < amount) {
				taken[i]++;
				sum += VALUES[i];
			}
		}
		for (int i = VALUES.length - 1; i >= 0; i--) {
			while (taken[i] > 0 && sum - VALUES[i] >= amount) {
				taken[i]--;
				sum -= VALUES[i];
			}
		}
		return new Payment(taken, split(sum - amount));
	}
}

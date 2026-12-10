package msr3.railmod.road;

import java.util.ArrayList;
import java.util.List;

/** The arithmetic of the bus timetable. */
public final class BusTimes {
	private static final int DAY = 86400;
	/** How long after its time a departure may still leave, when the bus was not back yet. */
	private static final int LATE = 600;
	public static final int MAX = 500;

	/** Whether a departure at 'time' is to go out at 'now' (seconds of the day, both). */
	public static boolean due(int time, double now) {
		return Math.floorMod((int) now - time, DAY) < LATE;
	}

	/** Every 'interval' seconds from 'from' up to and including 'to', which may be past midnight. */
	public static List<Integer> every(int from, int to, int interval) {
		List<Integer> times = new ArrayList<>();
		int end = to < from ? to + DAY : to;
		for (int t = from; t <= end && interval > 0 && times.size() < MAX; t += interval) {
			times.add(t % DAY);
		}
		return times;
	}

	private BusTimes() {
	}
}

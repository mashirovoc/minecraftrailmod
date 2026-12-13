package msr3.railmod.sim;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

/**
 * Chooses the times of the main line demo by trying them: not a test of anything, run only when asked for.
 * <pre>MSR3_TUNE="600 0,0,1,2,3 600" ./gradlew test --tests '*HonsenTuneTest' -i --rerun</pre>
 * (the cycle in seconds, the kinds of the trains in it, and for how many seconds to search). Each candidate is the
 * best so far with a change or two; it is run through without the game and kept if its trains are no later. The best
 * is printed as it would be written in HonsenTimetable.TIMES.
 */
@EnabledIfEnvironmentVariable(named = "MSR3_TUNE", matches = ".+")
class HonsenTuneTest {
	// long ones too: a local may let two trains by at one stop
	private static final int[] WAITS = {0, 45, 75, 105, 135, 170, 210, 270, 330, 400};

	private record Found(HonsenTimetable.Plan plan, HonsenSim.Result result) {
	}

	@Test
	void tune() {
		String[] asked = System.getenv("MSR3_TUNE").split(" ");
		int every = Integer.parseInt(asked[0]);
		int[] kinds = java.util.Arrays.stream(asked[1].split(",")).mapToInt(Integer::parseInt).toArray();
		long until = System.currentTimeMillis() + Integer.parseInt(asked[2]) * 1000L;
		AtomicReference<Found> best = new AtomicReference<>();
		long began = System.currentTimeMillis();
		int workers = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
		// a plan to start from, if one is given (the numbers as printed)
		String seed = System.getenv("MSR3_SEED");
		if (seed != null) {
			var plan = read(seed);
			best.set(new Found(plan, new HonsenSim().run(plan, 7200, 0.2)));
			System.out.println("TUNE seed " + best.get().result());
		}
		IntStream.range(0, workers).parallel().forEach(worker -> {
			HonsenSim sim = new HonsenSim();
			Random random = new Random(worker * 7919L + every);
			Found mine = null;
			int since = 0;
			int tried = 0;
			while (System.currentTimeMillis() < until) {
				// the first half of the time each searches on its own; then all work from the best found
				boolean together = seed != null || System.currentTimeMillis() > (began + until) / 2;
				if (together && best.get() != null && (mine == null || score(best.get()) < score(mine))) {
					mine = best.get();
				}
				HonsenTimetable.Plan plan = mine == null || !together && since > 60 ? scattered(random, every, kinds)
						: changed(random, mine.plan());
				if (!together && since > 60) {
					mine = null;
					since = 0;
				}
				var result = sim.run(plan, 7200, 0.2, mine == null ? 900 : mine.result().worst() + 40);
				tried++;
				since++;
				if (mine == null || score(new Found(plan, result)) <= score(mine)) {
					if (mine == null || score(new Found(plan, result)) < score(mine)) {
						since = 0;
					}
					mine = new Found(plan, result);
					Found found = mine;
					Found was = best.get();
					if (was == null || score(found) < score(was)) {
						best.set(found);
						System.out.println("TUNE " + found.result() + " after " + tried + " by " + worker);
					}
				}
			}
			System.out.println("TUNE worker " + worker + " tried " + tried);
		});
		System.out.println("TUNE best " + best.get().result() + "\nTUNEPLAN " + best.get().plan());
		var check = new HonsenSim().run(best.get().plan(), 5400, 0.05);
		System.out.println("TUNE check over an hour and a half: " + check);
	}

	private static HonsenTimetable.Plan read(String file) {
		try {
			List<int[]> rows = new ArrayList<>();
			var m = java.util.regex.Pattern.compile("\\{([0-9, ]+)\\}")
					.matcher(java.nio.file.Files.readString(java.nio.file.Path.of(file)));
			while (m.find()) {
				rows.add(java.util.Arrays.stream(m.group(1).split(",")).mapToInt(x -> Integer.parseInt(x.trim())).toArray());
			}
			return HonsenTimetable.Plan.of(rows.toArray(int[][]::new));
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	/** How good a plan is (less is better): its lateness, and something for each local that needs the third platform. */
	private static double score(Found found) {
		long bay = found.plan().slots().stream().filter(slot -> slot.kind() == 0 && slot.homeSiding() == 3).count();
		// and a great deal for any train more than two minutes late
		// a slow timetable is a poor one: something for every second allowed besides, and for every one spent creeping
		int allowed = 0;
		for (var slot : found.plan().slots()) {
			for (int k = 0; k < slot.holds().length; k += 3) {
				if (slot.holds()[k] >= 2) {
					allowed += slot.holds()[k + 2];
				}
			}
		}
		return found.result().score() + (System.getenv("MSR3_FIXHOME") == null ? 40 * bay : 0) + 100 * Math.max(0, found.result().worst() - 95) + 0.6 * allowed
				+ 0.4 * found.result().crawl();
	}

	private static int time(Random random, int every) {
		return random.nextInt(every / 10) * 10;
	}

	private static HonsenTimetable.Slot slot(Random random, int every, int kind) {
		int[] waits = new int[6];
		if (kind <= 1) {
			for (int i = 0; i < 6; i++) {
				waits[i] = random.nextBoolean() || kind == 1 ? 0 : WAITS[random.nextInt(WAITS.length)];
			}
		}
		return new HonsenTimetable.Slot(kind, time(random, every), time(random, every), waits, 1 + random.nextInt(3),
				1 + random.nextInt(2), new int[0]);
	}

	/** The stations each kind stops at between its ends. */
	private static final int[][] STOPS = {
			{2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13},
			{1, 4, 6, 8, 11},
			{11},
			{1, 4, 8, 11},
	};
	// long ones too: an express may be kept at a station till the local ahead is well on its way
	private static final int[] HELD = {0, 0, 10, 20, 35, 50, 75, 110, 150, 200, 240};
	/** Time allowed besides for a run held up by a train in front: it may be much. */
	private static final int[] ALLOWED = {0, 0, 0, 15, 25, 35, 50};
	/** Where each kind ends, either way: a run there may be allowed more too. */
	private static final int[][] ENDS = {{1, 14}, {0, 15}, {1, 14}, {0, 14}};

	private static int[] held(Random random, HonsenTimetable.Slot slot) {
		int way = random.nextInt(4);
		int station = STOPS[slot.kind()][random.nextInt(STOPS[slot.kind()].length)];
		if (way >= 2 && random.nextInt(3) == 0) {
			station = ENDS[slot.kind()][random.nextInt(2)];
		}
		int seconds = way >= 2 ? ALLOWED[random.nextInt(ALLOWED.length)] : HELD[random.nextInt(HELD.length)];
		List<int[]> holds = new ArrayList<>();
		for (int k = 0; k < slot.holds().length; k += 3) {
			if (slot.holds()[k] != way || slot.holds()[k + 1] != station) {
				holds.add(java.util.Arrays.copyOfRange(slot.holds(), k, k + 3));
			}
		}
		if (seconds > 0) {
			holds.add(new int[] {way, station, seconds});
		}
		return holds.stream().flatMapToInt(java.util.Arrays::stream).toArray();
	}

	private static HonsenTimetable.Plan scattered(Random random, int every, int[] kinds) {
		List<HonsenTimetable.Slot> slots = new ArrayList<>();
		for (int kind : kinds) {
			slots.add(slot(random, every, kind));
		}
		return new HonsenTimetable.Plan(every, slots);
	}

	private static HonsenTimetable.Plan changed(Random random, HonsenTimetable.Plan plan) {
		List<HonsenTimetable.Slot> slots = new ArrayList<>(plan.slots());
		int every = plan.every();
		for (int n = random.nextInt(3) == 0 ? 2 : 1; n > 0; n--) {
			int i = random.nextInt(slots.size());
			var s = slots.get(i);
			int[] waits = s.waits().clone();
			int down = s.down();
			int up = s.up();
			int home = s.homeSiding();
			int far = s.farSiding();
			int nudge = (random.nextBoolean() ? 1 : -1) * new int[] {5, 10, 20, 40, 90}[random.nextInt(4)];
			int[] holds = s.holds();
			int what = random.nextInt(10);
			// waits are the local's own; the others try a hold instead
			if (s.kind() > 1 && (what == 5 || what == 6)) {
				what = 7;
			}
			switch (what) {
				case 0 -> down = Math.floorMod(down + nudge, every);
				case 1 -> up = Math.floorMod(up + nudge, every);
				case 2 -> {
					down = Math.floorMod(down + nudge, every);
					up = Math.floorMod(up + nudge, every);
				}
				case 3 -> home = System.getenv("MSR3_FIXHOME") == null ? 1 + random.nextInt(3) : home == 3 ? 3 : 3 - home;
				case 4 -> far = 3 - far;
				case 5, 6 -> waits[random.nextInt(6)] = WAITS[random.nextInt(WAITS.length)];
				default -> holds = held(random, s);
			}
			slots.set(i, new HonsenTimetable.Slot(s.kind(), down, up, waits, home, far, holds));
		}
		return new HonsenTimetable.Plan(every, slots);
	}
}

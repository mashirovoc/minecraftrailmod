package msr3.railmod.sim;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DutyTimesTest {
	private final List<TimetableCalculator.Entry> entries = List.of(entry(0, 0), entry(100, 120), entry(300, 300));

	private static TimetableCalculator.Entry entry(int arrive, int depart) {
		return new TimetableCalculator.Entry(UUID.randomUUID(), List.of(), arrive, depart, 0, 0);
	}

	@Test
	void aTimeSetByHandReplacesTheCalculatedOne() {
		assertEquals(120, DutyPlanner.leaves(entries, List.of(), 1));
		assertEquals(120, DutyPlanner.leaves(entries, List.of(-1, -1, -1), 1));
		assertEquals(180, DutyPlanner.leaves(entries, List.of(-1, 180, -1), 1));
		var calls = DutyPlanner.calls(List.of(new DutyPlanner.Leg(1000, entries, List.of(-1, 180, -1))), UUID.randomUUID(), 60);
		assertEquals(1180, calls.get(1).departure());
	}

	@Test
	void holdingAStopPushesTheArrivalBack() {
		assertEquals(300, DutyPlanner.duration(entries, List.of()));
		assertEquals(360, DutyPlanner.duration(entries, List.of(-1, 180, -1)));
	}
}

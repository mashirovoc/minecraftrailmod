package msr3.railmod.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The main line demo's trains, run for three hours. */
class HonsenTimetableTest {
	@Test
	void theTrainsKeepTimeWithoutGettingStuckOrOverlapping() {
		var result = new HonsenSim().run(HonsenTimetable.Plan.of(HonsenTimetable.TIMES), 10800, 0.05);
		System.out.println("HON " + result);
		assertNull(result.trouble());
		assertEquals(0, result.overlaps());
		// (the run counts lateness beyond the first 15 s: none is to be more than two minutes late in all)
		assertTrue(result.worst() <= 105, "late: " + result);
	}
}

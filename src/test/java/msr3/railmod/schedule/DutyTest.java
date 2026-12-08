package msr3.railmod.schedule;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DutyTest {
	private static Duty.Trip trip(int time, int arrival) {
		return new Duty.Trip(UUID.randomUUID(), UUID.randomUUID(), time, arrival);
	}

	@Test
	void aLongGapSendsTheTrainBackToTheDepot() {
		var blocks = Duty.blocks(List.of(trip(40000, 40600), trip(21600, 22200), trip(22800, 23400)), 1800);
		assertEquals(2, blocks.size());
		assertEquals(2, blocks.get(0).size());
		assertEquals(21600, blocks.get(0).get(0).time());
	}
}

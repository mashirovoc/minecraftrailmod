package msr3.railmod.road;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoadPacksTest {
	@Test
	void theListSaysWhichCarsDriveAbout() {
		List<String> list = List.of("HojyoCars_FireFighter", "!HojyoCars_FireFighter_LadderCar", "HojyoCars_Toyota");
		assertTrue(RoadPacks.inTraffic("HojyoCars_Toyota_Aqua_1", list));
		assertFalse(RoadPacks.inTraffic("HojyoCars_FireFighter_Pump", list));
		assertFalse(RoadPacks.inTraffic("HojyoCars_FireFighter_LadderCar", list));
		assertFalse(RoadPacks.inTraffic("HojyoCars_Shirota_Forklift", list));
		assertFalse(RoadPacks.inTraffic("HojyoCars_Shirota_Forklift", List.of()));
		assertTrue(RoadPacks.inTraffic("HojyoCars_Toyota_Aqua_1", List.of()));
	}
}

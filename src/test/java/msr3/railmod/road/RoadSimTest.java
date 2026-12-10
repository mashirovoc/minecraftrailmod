package msr3.railmod.road;

import msr3.railmod.track.Anchor;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoadSimTest {
	private final TrackNetwork roads = new TrackNetwork();

	RoadSimTest() throws TrackException {
		Vec east = new Vec(1, 0, 0);
		roads.connect(new Anchor(Anchor.Kind.FREE, new Vec(0, 0, 0), east, null),
				new Anchor(Anchor.Kind.FREE, new Vec(200, 0, 0), east, null), new TrackLimits(5, 200));
	}

	@Test
	void carsRunTheWayTheRoadWasDrawnKeepTheirDistanceAndLeaveAtTheMarker() {
		RoadSim sim = new RoadSim(new Random(1));
		UUID id = UUID.randomUUID();
		Map<UUID, RoadMarker> markers = Map.of(id, new RoadMarker(id, RoadMarker.Kind.DESPAWN, new Vec(100, 0, 0), 0));
		RoadSim.Car first = sim.spawn(roads, new Vec(40, 0, 0));
		assertNotNull(first);
		assertNull(sim.spawn(roads, new Vec(45, 0, 0)), "no room");
		RoadSim.Car second = sim.spawn(roads, new Vec(5, 0, 0));
		assertNotNull(second);
		double closest = Double.MAX_VALUE;
		for (int i = 0; i < 20 * 30 && !sim.cars().isEmpty(); i++) {
			sim.step(roads, markers, 0.05);
			if (sim.cars().size() == 2) {
				closest = Math.min(closest, first.s() - second.s());
			}
			sim.cars().forEach(c -> assertTrue(c.s() <= 101, "past the marker at " + c.s()));
		}
		assertTrue(closest >= 7, "too close: " + closest);
		assertEquals(0, sim.cars().size());
	}
}

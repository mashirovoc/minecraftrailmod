package msr3.railmod.road;

import msr3.railmod.track.Anchor;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoadSimTest {
	private final TrackNetwork roads = new TrackNetwork();
	private final Map<UUID, RoadMarker> markers = new HashMap<>();
	private final RoadSim sim = new RoadSim(new Random(1));

	private void road(double x0, double z0, double x1, double z1) throws TrackException {
		Vec along = new Vec(x1 - x0, 0, z1 - z0).normalize();
		roads.connect(new Anchor(Anchor.Kind.FREE, new Vec(x0, 0, z0), along, null),
				new Anchor(Anchor.Kind.FREE, new Vec(x1, 0, z1), along, null), new TrackLimits(5, 200));
	}

	/** A half circle from the end of one street into the start of the next, which runs the other way. */
	private void turn(double x0, double z0, double x1, double z1) {
		var from = roads.nearestNode(new Vec(x0, 0, z0), 1);
		var to = roads.nearestNode(new Vec(x1, 0, z1), 1);
		roads.putSegment(new msr3.railmod.track.TrackSegment(UUID.randomUUID(), from.id(), 1, 27, to.id(), -1, 27));
	}

	private RoadMarker put(RoadMarker.Kind kind, double x, double z, int value) {
		RoadMarker marker = new RoadMarker(UUID.randomUUID(), kind, new Vec(x, 0, z), value, "");
		markers.put(marker.id(), marker);
		return marker;
	}

	private RoadSim.Car car(double x, double z) {
		return sim.spawn(roads, new Vec(x, 0, z), "", false, 4.4);
	}

	@Test
	void carsKeepTheirDistanceAndLeaveAtTheMarker() throws TrackException {
		road(0, 0, 200, 0);
		put(RoadMarker.Kind.DESPAWN, 100, 0, 0);
		RoadLayout layout = new RoadLayout(roads, markers);
		RoadSim.Car first = car(40, 0);
		assertNotNull(first);
		assertNull(car(45, 0), "no room");
		RoadSim.Car second = car(5, 0);
		double closest = Double.MAX_VALUE;
		for (int i = 0; i < 20 * 30 && !sim.cars().isEmpty(); i++) {
			sim.step(layout, RoadSim.Surroundings.CLEAR, 0.05);
			if (sim.cars().size() == 2) {
				closest = Math.min(closest, first.s() - second.s());
			}
			sim.cars().forEach(c -> assertTrue(c.s() <= 101, "past the marker at " + c.s()));
		}
		assertTrue(closest >= 6, "too close: " + closest);
		assertEquals(0, sim.cars().size());
	}

	@Test
	void standsBeforeARedSignalAndGoesOnGreen() throws TrackException {
		road(0, 0, 200, 0);
		put(RoadMarker.Kind.SIGNAL, 60, 0, 0);
		RoadLayout layout = new RoadLayout(roads, markers);
		RoadSim.Car car = car(5, 0);
		for (int i = 0; i < 20 * 20; i++) {
			sim.step(layout, new RoadSim.Surroundings(m -> true, List.of()), 0.05);
		}
		assertEquals(0, car.speed, 0.01);
		assertTrue(car.s() + 2.2 <= 60.01 && car.s() > 55, "stands at " + car.s());
		for (int i = 0; i < 20 * 5; i++) {
			sim.step(layout, RoadSim.Surroundings.CLEAR, 0.05);
		}
		assertTrue(car.s() > 65);
	}

	@Test
	void takesTurnsWhereRoadsCross() throws TrackException {
		road(0, 0, 100, 0);
		road(50, -50, 50, 50);
		RoadLayout layout = new RoadLayout(roads, markers);
		RoadSim.Car east = car(5, 0);
		RoadSim.Car south = car(50, -45);
		double closest = Double.MAX_VALUE;
		for (int i = 0; i < 20 * 40 && !sim.cars().isEmpty(); i++) {
			sim.step(layout, RoadSim.Surroundings.CLEAR, 0.05);
			if (sim.cars().size() == 2) {
				closest = Math.min(closest, RoadSim.position(roads, east).distance(RoadSim.position(roads, south)));
			}
		}
		assertTrue(closest > 3, "they met: " + closest);
		assertEquals(0, sim.cars().size(), "both got through");
	}

	@Test
	void aBusLeavesItsDepotCallsAtItsStopsAndGoesBackIntoIt() throws TrackException {
		road(0, 0, 260, 0);
		RoadMarker depot = put(RoadMarker.Kind.BUS_DEPOT, 5, 0, 0);
		RoadMarker a = put(RoadMarker.Kind.BUS_STOP, 20, 0, 0);
		RoadMarker b = put(RoadMarker.Kind.BUS_STOP, 80, 0, 0);
		RoadMarker c = put(RoadMarker.Kind.BUS_STOP, 150, 0, 0);
		RoadLayout layout = new RoadLayout(roads, markers);
		BusRoute route = new BusRoute(UUID.randomUUID(), "1", List.of(a.id(), b.id(), c.id()), 60);
		assertNull(sim.spawnBus(layout, depot.id(), route, "", 10), "no way back on a road that only goes on");
		// close the loop: round, back along a second street and into the depot end again
		road(260, 40, 0, 40);
		turn(260, 0, 260, 40);
		turn(0, 40, 0, 0);
		layout = new RoadLayout(roads, markers);
		RoadSim.Car bus = sim.spawnBus(layout, depot.id(), route, "", 10);
		assertNotNull(bus);
		double stoodAtB = 0;
		double furthest = 0;
		for (int i = 0; i < 20 * 200 && !sim.cars().isEmpty(); i++) {
			sim.step(layout, RoadSim.Surroundings.CLEAR, 0.05);
			stoodAtB += bus.speed < 0.2 && Math.abs(bus.s() + 5 - 80) < 2 ? 0.05 : 0;
			furthest = Math.max(furthest, bus.s());
		}
		assertTrue(stoodAtB > 7, "waited " + stoodAtB);
		assertEquals(0, sim.cars().size());
	}

	@Test
	void stopsBeforeACrossingAndDoesNotStandOnTheRails() throws TrackException {
		road(0, 0, 200, 0);
		put(RoadMarker.Kind.CROSSING, 60, 0, 0);
		RoadLayout layout = new RoadLayout(roads, markers);
		RoadSim.Car car = car(5, 0);
		boolean stood = false;
		for (int i = 0; i < 20 * 20; i++) {
			sim.step(layout, RoadSim.Surroundings.CLEAR, 0.05);
			stood |= car.speed < 0.05 && car.s() > 45 && car.s() < 53;
		}
		assertTrue(stood, "went through without stopping");
		assertTrue(car.s() > 70, "never crossed");

		sim.remove(car);
		// something stands just past the rails: the next one waits at the line
		RoadSim.Car next = car(5, 0);
		var past = new RoadSim.Surroundings(m -> false, List.of(new RoadSim.Obstacle(new Vec(68, 0, 0), 1)));
		for (int i = 0; i < 20 * 20; i++) {
			sim.step(layout, past, 0.05);
		}
		assertTrue(next.s() + 2.2 <= 54.6, "on the rails at " + next.s());
	}

	@Test
	void oneCrossingSpansADoubleTrackButNotAFarOne() throws TrackException {
		road(0, 0, 200, 0);
		TrackNetwork rails = new TrackNetwork();
		for (double x : new double[] {60, 64, 120}) {
			Vec north = new Vec(0, 0, 1);
			rails.connect(new Anchor(Anchor.Kind.FREE, new Vec(x, 0, -50), north, null),
					new Anchor(Anchor.Kind.FREE, new Vec(x, 0, 50), north, null), new TrackLimits(20, 60));
		}
		var curve = roads.curve(roads.segments().iterator().next().id());
		Crossings.Site site = Crossings.find(rails, curve, 58);
		assertNotNull(site);
		assertEquals(62, site.centre().x(), 0.6);
		assertEquals(2, site.half(), 0.6);
		assertEquals(120, Crossings.find(rails, curve, 118).centre().x(), 0.6);
		assertNull(Crossings.find(rails, curve, 20));
	}

	@Test
	void aRoadSplitUnderACarKeepsItDriving() throws TrackException {
		road(0, 0, 200, 0);
		RoadLayout layout = new RoadLayout(roads, markers);
		RoadSim.Car car = car(5, 0);
		for (int i = 0; i < 20 * 5; i++) {
			sim.step(layout, RoadSim.Surroundings.CLEAR, 0.05);
		}
		double x = RoadSim.position(roads, car).x();
		roads.split(car.segment(), 100);
		layout = new RoadLayout(roads, markers);
		sim.relaid(layout);
		assertEquals(x, RoadSim.position(roads, car).x(), 0.5);
		for (int i = 0; i < 20 * 20 && !sim.cars().isEmpty(); i++) {
			sim.step(layout, RoadSim.Surroundings.CLEAR, 0.05);
			x = sim.cars().isEmpty() ? x : RoadSim.position(roads, car).x();
		}
		assertTrue(x > 190, "stopped at " + x);
	}

	@Test
	void turningRightIsKnown() throws TrackException {
		Vec east = new Vec(1, 0, 0);
		// south is the driver's right when heading east
		roads.connect(new Anchor(Anchor.Kind.FREE, new Vec(0, 0, 0), east, null),
				new Anchor(Anchor.Kind.FREE, new Vec(30, 0, 30), new Vec(0, 0, 1), null), new TrackLimits(5, 200));
		roads.connect(new Anchor(Anchor.Kind.FREE, new Vec(100, 0, 0), east, null),
				new Anchor(Anchor.Kind.FREE, new Vec(130, 0, -30), new Vec(0, 0, -1), null), new TrackLimits(5, 200));
		RoadLayout layout = new RoadLayout(roads, markers);
		for (var segment : roads.segments()) {
			assertEquals(roads.curve(segment.id()).position(0).x() < 50, layout.turnsRight(segment.id()));
		}
	}

	@Test
	void aDriverPicksTheSideAtAForkAndStaysOnTheRoad() throws TrackException {
		road(0, 0, 50, 0);
		var node = roads.nearestNode(new Vec(50, 0, 0), 1);
		var from = new Anchor(Anchor.Kind.NODE, node.position(), node.direction(), node.id());
		Vec east = new Vec(1, 0, 0);
		roads.connect(from, new Anchor(Anchor.Kind.FREE, new Vec(100, 0, 0), east, null), new TrackLimits(5, 200));
		roads.connect(from, new Anchor(Anchor.Kind.FREE, new Vec(80, 0, 30), new Vec(0, 0, 1), null), new TrackLimits(5, 200));
		RoadLayout layout = new RoadLayout(roads, markers);
		for (int wish : new int[] {1, 0}) {
			RoadSim.Car bus = sim.park(roads, new Vec(10, 0, 0), "", 10);
			assertNotNull(bus);
			bus.throttle = 1;
			bus.wish = wish;
			for (int i = 0; i < 20 * 14; i++) {
				sim.step(layout, RoadSim.Surroundings.CLEAR, 0.05);
			}
			Vec at = RoadSim.position(roads, bus);
			assertTrue(wish == 1 ? at.z() > 3 : Math.abs(at.z()) < 0.01 && at.x() > 50, "wish " + wish + " ended at " + at);
			sim.remove(bus);
		}
	}

	@Test
	void aBusPassesAStopNobodyWantsAndHaltsWhenTheButtonIsPressed() throws TrackException {
		road(0, 0, 260, 0);
		road(260, 40, 0, 40);
		turn(260, 0, 260, 40);
		turn(0, 40, 0, 0);
		RoadMarker depot = put(RoadMarker.Kind.BUS_DEPOT, 5, 0, 0);
		RoadMarker a = put(RoadMarker.Kind.BUS_STOP, 60, 0, 0);
		RoadMarker b = put(RoadMarker.Kind.BUS_STOP, 150, 0, 0);
		RoadLayout layout = new RoadLayout(roads, markers);
		BusRoute route = new BusRoute(UUID.randomUUID(), "1", List.of(a.id(), b.id()), 60);
		var nobody = new RoadSim.Surroundings(m -> false, List.of(), m -> false);
		for (boolean pressed : new boolean[] {false, true}) {
			RoadSim.Car bus = sim.spawnBus(layout, depot.id(), route, "", 10);
			assertNotNull(bus);
			bus.requested = pressed;
			double stood = 0;
			for (int i = 0; i < 20 * 40 && bus.s() < 100; i++) {
				sim.step(layout, nobody, 0.05);
				stood += bus.speed < 0.1 && bus.s() > 40 ? 0.05 : 0;
			}
			assertTrue(pressed ? stood > 8 : stood == 0, "pressed " + pressed + " stood " + stood);
			sim.remove(bus);
		}
	}

	@Test
	void timetableTimes() {
		assertEquals(List.of(25200, 25800, 26400), BusTimes.every(25200, 26400, 600));
		assertEquals(List.of(86100, 300), BusTimes.every(86100, 300, 600));
		assertTrue(BusTimes.due(25200, 25205));
		assertTrue(!BusTimes.due(25200, 25199) && !BusTimes.due(25200, 25800));
	}

	@Test
	void signalGroupsTakeTurns() {
		assertEquals(Signals.Colour.GREEN, Signals.colour(0, 0));
		assertEquals(Signals.Colour.RED, Signals.colour(1, 0));
		assertEquals(Signals.Colour.YELLOW, Signals.colour(0, 26 * 20));
		assertEquals(Signals.Colour.GREEN, Signals.colour(1, 31 * 20));
	}
}

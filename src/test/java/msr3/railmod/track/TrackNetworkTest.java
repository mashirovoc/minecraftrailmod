package msr3.railmod.track;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrackNetworkTest {
	private static final TrackLimits LIMITS = new TrackLimits(20, 60);
	private static final Vec EAST = new Vec(1, 0, 0);

	private static Anchor free(double x, double y, double z, Vec direction) {
		return new Anchor(Anchor.Kind.FREE, new Vec(x, y, z), direction.normalize(), null);
	}

	private static TrackSegment straight(TrackNetwork network, double length) throws TrackException {
		return network.connect(free(0, 0, 0, EAST), free(length, 0, 0, EAST), LIMITS);
	}

	private static SpeedMarker marker(TrackNetwork network, UUID segment, double s) {
		SpeedMarker marker = new SpeedMarker(UUID.randomUUID(), segment, s, MarkerDirection.BOTH, 60,
				UUID.randomUUID(), 0, "");
		network.putMarker(marker);
		return marker;
	}

	@Test
	void straightTrackHasExactLengthAndPositions() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		TrackSegment segment = straight(network, 100);
		TrackCurve curve = network.curve(segment.id());
		assertEquals(100, curve.length(), 1e-6);
		assertEquals(25, curve.position(25).x(), 0.01);
		assertEquals(Double.POSITIVE_INFINITY, curve.minRadius());
	}

	@Test
	void quarterTurnIsCloseToACircle() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		TrackSegment segment = network.connect(free(0, 0, 0, EAST), free(100, 0, 100, new Vec(0, 0, 1)), LIMITS);
		TrackCurve curve = network.curve(segment.id());
		assertEquals(100 * Math.PI / 2, curve.length(), 0.2);
		assertEquals(100, curve.minRadius(), 2);
	}

	@Test
	void rejectsTightOrSteepTrackWithoutChangingAnything() {
		TrackNetwork network = new TrackNetwork();
		assertEquals(TrackError.TOO_TIGHT, assertThrows(TrackException.class,
				() -> network.connect(free(0, 0, 0, EAST), free(5, 0, 5, new Vec(0, 0, 1)), LIMITS)).error());
		assertEquals(TrackError.TOO_STEEP, assertThrows(TrackException.class,
				() -> network.connect(free(0, 0, 0, EAST), free(20, 5, 0, EAST), LIMITS)).error());
		assertTrue(network.nodes().isEmpty());
	}

	@Test
	void splitKeepsShapeAndMarkers() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		TrackSegment segment = network.connect(free(0, 0, 0, EAST), free(100, 0, 100, new Vec(0, 0, 1)), LIMITS);
		Vec before = network.curve(segment.id()).position(120);
		SpeedMarker far = marker(network, segment.id(), 120);

		network.split(segment.id(), 50);

		assertEquals(2, network.segments().size());
		var moved = network.markers().iterator().next();
		assertEquals(far.id(), moved.id());
		assertEquals(0, network.curve(moved.segment()).position(moved.s()).distance(before), 0.05);
	}

	@Test
	void branchingFromTheMiddleMakesASwitch() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		straight(network, 100);
		Anchor onTrack = TrackPlanner.anchor(network, new Vec(40, 0, 0.3), -90);
		assertEquals(Anchor.Kind.SEGMENT, onTrack.kind());

		network.connect(onTrack, free(100, 0, 10, EAST), LIMITS);

		UUID junction = network.nearestNode(new Vec(40, 0, 0), 0.1).id();
		assertEquals(3, network.segmentsAt(junction).size());
	}

	@Test
	void extendingFromAnEndNodeReusesIt() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		straight(network, 50);
		Anchor end = TrackPlanner.anchor(network, new Vec(50.4, 0, 0), 0);
		assertEquals(Anchor.Kind.NODE, end.kind());
		network.connect(end, free(100, 0, 0, EAST), LIMITS);
		assertEquals(3, network.nodes().size());
	}

	@Test
	void removingTrackAlsoRemovesMarkersAndLooseNodes() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		TrackSegment segment = straight(network, 50);
		marker(network, segment.id(), 10);
		network.removeSegment(segment.id());
		assertTrue(network.nodes().isEmpty());
		assertTrue(network.markers().isEmpty());
	}

	@Test
	void movingANodeScalesMarkerPositions() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		TrackSegment segment = straight(network, 50);
		marker(network, segment.id(), 25);
		network.moveNode(segment.b(), new Vec(100, 0, 0), LIMITS);
		assertEquals(100, network.curve(segment.id()).length(), 1e-6);
		assertEquals(50, network.markers().iterator().next().s(), 1e-6);
	}

	@Test
	void keepsTheGaugeOverSplitsAndRefusesToMixGauges() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		TrackSegment wide = network.connect(free(0, 0, 0, EAST), free(100, 0, 0, EAST), LIMITS, RailStyle.STANDARD);
		network.split(wide.id(), 50);
		assertTrue(network.segments().stream().allMatch(s -> s.rail().equals(RailStyle.STANDARD)));
		Anchor end = TrackPlanner.anchor(network, new Vec(100, 0, 0), -90);
		assertEquals(TrackError.GAUGE, assertThrows(TrackException.class,
				() -> network.connect(end, free(150, 0, 0, EAST), LIMITS, RailStyle.NARROW)).error());
		network.connect(end, free(150, 0, 0, EAST), LIMITS, RailStyle.STANDARD);
	}

	@Test
	void cantIsAutomaticUntilSetAndKeptWhenSet() {
		var network = new TrackNetwork();
		var a = new TrackNode(java.util.UUID.randomUUID(), new Vec(0, 0, 0), new Vec(1, 0, 0));
		var b = new TrackNode(java.util.UUID.randomUUID(), new Vec(100, 0, 0), new Vec(1, 0, 0));
		network.putNode(a);
		network.putNode(b);
		var segment = new TrackSegment(java.util.UUID.randomUUID(), a.id(), 1, 33, b.id(), -1, 33, RailStyle.STANDARD);
		network.putSegment(segment);
		assertEquals(151, network.cantMm(segment));
		assertTrue(network.cantAccel(segment.id()) > 0.9);
		network.putSegment(segment.withCant(0));
		assertEquals(0, network.cantAccel(segment.id()), 1e-9);
	}
}

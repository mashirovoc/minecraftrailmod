package msr3.railmod.people;

import msr3.railmod.track.Vec;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WalkGraphTest {
	private final WalkGraph graph = new WalkGraph();

	private UUID node(double x, double z) {
		UUID id = UUID.randomUUID();
		graph.put(new WalkGraph.Node(id, new Vec(x, 0, z), WalkGraph.Kind.PATH, 0));
		return id;
	}

	@Test
	void takesTheShortestWayBothDirections() {
		UUID a = node(0, 0), b = node(10, 0), c = node(20, 0), round = node(10, 30), alone = node(50, 50);
		graph.join(a, b);
		graph.join(b, c);
		graph.join(a, round);
		graph.join(round, c);
		assertEquals(3, graph.way(a, c).size());
		assertEquals(b, graph.way(c, a).get(1).id());
		assertTrue(graph.way(a, alone).isEmpty());
		graph.remove(b);
		assertEquals(round, graph.way(a, c).get(1).id());
	}

	@Test
	void morningsAreBusyAndNightsQuiet() {
		assertTrue(WalkGraph.busy(8 * 3600) > WalkGraph.busy(13 * 3600));
		assertTrue(WalkGraph.busy(3 * 3600) < WalkGraph.busy(13 * 3600));
	}
}

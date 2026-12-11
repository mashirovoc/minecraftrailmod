package msr3.railmod.people;

import msr3.railmod.track.Vec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;

/** The lines people walk along: points joined both ways. Some points are entrances or places to wait for a train. */
public final class WalkGraph {
	public enum Kind {
		PATH, ENTRANCE, WAIT
	}

	/** rate: people a minute coming in at an entrance. */
	public record Node(UUID id, Vec position, Kind kind, int rate) {
	}

	private final Map<UUID, Node> nodes = new LinkedHashMap<>();
	private final Map<UUID, Set<UUID>> edges = new HashMap<>();

	public Map<UUID, Node> nodes() {
		return nodes;
	}

	public Set<UUID> next(UUID id) {
		return edges.getOrDefault(id, Set.of());
	}

	public void put(Node node) {
		nodes.put(node.id(), node);
	}

	public void join(UUID a, UUID b) {
		if (!a.equals(b) && nodes.containsKey(a) && nodes.containsKey(b)) {
			edges.computeIfAbsent(a, k -> new HashSet<>()).add(b);
			edges.computeIfAbsent(b, k -> new HashSet<>()).add(a);
		}
	}

	public void remove(UUID id) {
		nodes.remove(id);
		edges.remove(id);
		edges.values().forEach(set -> set.remove(id));
	}

	/** The node nearest a point, within 'within'; null if none. */
	public Node nearest(Vec at, double within) {
		return nodes.values().stream().filter(n -> n.position().distance(at) < within)
				.min(Comparator.comparingDouble(n -> n.position().distance(at))).orElse(null);
	}

	/** The shortest way from one node to another, both ends included; empty when they are not joined. */
	public List<Node> way(UUID from, UUID to) {
		record Step(UUID node, double distance, Step before) {
		}
		if (!nodes.containsKey(from) || !nodes.containsKey(to)) {
			return List.of();
		}
		var open = new PriorityQueue<Step>(Comparator.comparingDouble(Step::distance));
		Set<UUID> done = new HashSet<>();
		open.add(new Step(from, 0, null));
		while (!open.isEmpty()) {
			Step step = open.remove();
			if (step.node().equals(to)) {
				List<Node> way = new ArrayList<>();
				for (Step s = step; s != null; s = s.before()) {
					way.add(nodes.get(s.node()));
				}
				Collections.reverse(way);
				return way;
			}
			if (!done.add(step.node())) {
				continue;
			}
			for (UUID next : next(step.node())) {
				open.add(new Step(next, step.distance() + nodes.get(step.node()).position().distance(nodes.get(next).position()), step));
			}
		}
		return List.of();
	}

	/** How busy a time of day is, 1 for the middle of the day: crowded mornings and evenings, quiet nights. */
	public static double busy(double secondsOfDay) {
		int hour = (int) (secondsOfDay / 3600) % 24;
		if (hour >= 7 && hour < 9) {
			return 3;
		}
		if (hour >= 17 && hour < 20) {
			return 2.5;
		}
		return hour >= 1 && hour < 5 ? 0.1 : hour >= 22 || hour < 6 ? 0.4 : 1;
	}
}

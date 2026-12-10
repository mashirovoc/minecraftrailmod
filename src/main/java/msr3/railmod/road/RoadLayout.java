package msr3.railmod.road;

import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;

/**
 * What follows from the drawn roads and markers, worked out once after each change: where the markers sit, where
 * roads cross or join, which have priority, and the way between two places.
 */
public final class RoadLayout {
	public record Placed(RoadMarker marker, UUID segment, double s) {
	}

	/** One road's part of a crossing: the stretch s0 to s1 comes too near the other road. */
	public record Conflict(int zone, int side, double s0, double s1) {
	}

	public record Point(UUID segment, double s) {
	}

	private static final double NEAR = 2.5;

	private final TrackNetwork roads;
	private final Map<UUID, List<Placed>> markers = new HashMap<>();
	private final Map<UUID, Placed> byId = new HashMap<>();
	private final Map<UUID, List<Conflict>> conflicts = new HashMap<>();
	private final Set<UUID> priority = new HashSet<>();

	public RoadLayout(TrackNetwork roads, Map<UUID, RoadMarker> all) {
		this.roads = roads;
		for (RoadMarker marker : all.values()) {
			var hit = roads.nearestSegment(marker.position(), 2);
			if (hit == null) {
				continue;
			}
			Placed placed = new Placed(marker, hit.segment(), hit.s());
			byId.put(marker.id(), placed);
			markers.computeIfAbsent(hit.segment(), k -> new ArrayList<>()).add(placed);
			if (marker.kind() == RoadMarker.Kind.PRIORITY) {
				priority.add(hit.segment());
			}
		}
		markers.values().forEach(list -> list.sort(Comparator.comparingDouble(Placed::s)));
		findConflicts();
	}

	public TrackNetwork roads() {
		return roads;
	}

	public List<Placed> markers(UUID segment) {
		return markers.getOrDefault(segment, List.of());
	}

	public Placed marker(UUID id) {
		return byId.get(id);
	}

	public List<Conflict> conflicts(UUID segment) {
		return conflicts.getOrDefault(segment, List.of());
	}

	public boolean priority(UUID segment) {
		return priority.contains(segment);
	}

	/** The roads leading on from the end of one. */
	public List<UUID> onward(UUID segment) {
		TrackSegment from = roads.segment(segment);
		if (from == null) {
			return List.of();
		}
		Vec arriving = roads.curve(segment).tangent(roads.curve(segment).length());
		return roads.segmentsAt(from.b()).stream().filter(n -> n.a().equals(from.b()) && !n.id().equals(segment))
				.filter(n -> {
					Vec leaving = roads.curve(n.id()).tangent(0);
					return arriving.x() * leaving.x() + arriving.z() * leaving.z() > 0;
				})
				.map(TrackSegment::id).sorted().toList();
	}

	/** How much a road's heading changes from its start to its end, radians; positive is to the right. */
	public double turn(UUID segment) {
		TrackCurve curve = roads.curve(segment);
		Vec in = curve.tangent(0);
		Vec out = curve.tangent(curve.length());
		// yaw grows clockwise seen from above
		double turned = Math.atan2(-out.x(), out.z()) - Math.atan2(-in.x(), in.z());
		return Math.atan2(Math.sin(turned), Math.cos(turned));
	}

	/** With traffic on the left, right turns give way to oncoming traffic. */
	public boolean turnsRight(UUID segment) {
		return turn(segment) > Math.toRadians(30);
	}

	/** Of the ways on, the one that bends least. */
	public UUID straightest(List<UUID> onward) {
		return onward.stream().min(Comparator.comparingDouble(id -> Math.abs(turn(id)))).orElseThrow();
	}

	private void findConflicts() {
		List<TrackSegment> all = new ArrayList<>(roads.segments());
		Map<UUID, List<Vec>> samples = new HashMap<>();
		Map<UUID, double[]> boxes = new HashMap<>();
		for (TrackSegment segment : all) {
			TrackCurve curve = roads.curve(segment.id());
			List<Vec> points = new ArrayList<>();
			double[] box = {1e12, 1e12, -1e12, -1e12};
			for (double s = 0; s <= curve.length(); s += 1) {
				Vec p = curve.position(s);
				points.add(p);
				box[0] = Math.min(box[0], p.x() - NEAR);
				box[1] = Math.min(box[1], p.z() - NEAR);
				box[2] = Math.max(box[2], p.x() + NEAR);
				box[3] = Math.max(box[3], p.z() + NEAR);
			}
			samples.put(segment.id(), points);
			boxes.put(segment.id(), box);
		}
		int zone = 0;
		for (int i = 0; i < all.size(); i++) {
			for (int j = i + 1; j < all.size(); j++) {
				TrackSegment a = all.get(i), b = all.get(j);
				// one after the other, or parting from the same point: keeping distance is enough there
				if (a.b().equals(b.a()) || b.b().equals(a.a()) || a.a().equals(b.a())) {
					continue;
				}
				double[] x = boxes.get(a.id()), y = boxes.get(b.id());
				if (x[0] > y[2] || y[0] > x[2] || x[1] > y[3] || y[1] > x[3]) {
					continue;
				}
				double[] onA = near(samples.get(a.id()), samples.get(b.id()));
				double[] onB = near(samples.get(b.id()), samples.get(a.id()));
				if (onA != null && onB != null) {
					conflicts.computeIfAbsent(a.id(), k -> new ArrayList<>()).add(new Conflict(zone, 0, onA[0], onA[1]));
					conflicts.computeIfAbsent(b.id(), k -> new ArrayList<>()).add(new Conflict(zone, 1, onB[0], onB[1]));
					zone++;
				}
			}
		}
		conflicts.values().forEach(list -> list.sort(Comparator.comparingDouble(Conflict::s0)));
	}

	/** The first and last distance along 'own' within reach of 'other', at about the same height; or null. */
	private static double[] near(List<Vec> own, List<Vec> other) {
		int first = -1;
		int last = -1;
		for (int i = 0; i < own.size(); i++) {
			Vec p = own.get(i);
			for (Vec q : other) {
				if (Math.hypot(p.x() - q.x(), p.z() - q.z()) < NEAR && Math.abs(p.y() - q.y()) < 3) {
					first = first < 0 ? i : first;
					last = i;
					break;
				}
			}
		}
		return first < 0 ? null : new double[] {first, last};
	}

	/** The segments from one point to another, driving only forwards; empty when there is no way. */
	public List<UUID> way(Point from, Point to) {
		if (from.segment().equals(to.segment()) && to.s() >= from.s()) {
			return List.of(from.segment());
		}
		record Step(UUID segment, double distance, Step before) {
		}
		var open = new PriorityQueue<Step>(Comparator.comparingDouble(Step::distance));
		Set<UUID> done = new HashSet<>();
		Step start = new Step(from.segment(), roads.curve(from.segment()).length() - from.s(), null);
		for (UUID next : onward(from.segment())) {
			open.add(new Step(next, start.distance(), start));
		}
		while (!open.isEmpty()) {
			Step step = open.remove();
			if (step.segment().equals(to.segment())) {
				List<UUID> path = new ArrayList<>();
				for (Step s = step; s != null; s = s.before()) {
					path.add(s.segment());
				}
				Collections.reverse(path);
				return path;
			}
			if (!done.add(step.segment())) {
				continue;
			}
			double end = step.distance() + roads.curve(step.segment()).length();
			for (UUID next : onward(step.segment())) {
				open.add(new Step(next, end, step));
			}
		}
		return List.of();
	}
}

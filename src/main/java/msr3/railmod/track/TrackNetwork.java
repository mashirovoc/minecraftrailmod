package msr3.railmod.track;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Nodes, segments and markers of one dimension. All edits go through this class. */
public final class TrackNetwork {
	public record Hit(UUID segment, double s, double distance) {
	}

	private final Map<UUID, TrackNode> nodes = new LinkedHashMap<>();
	private final Map<UUID, TrackSegment> segments = new LinkedHashMap<>();
	/** Raised at every change of the track: what is worked out from it (see derived) is then worked out again. */
	private int shape;
	private int derivedAt = -1;
	private Object derived;

	/** Something worked out from the track alone, kept until the track changes. */
	@SuppressWarnings("unchecked")
	public synchronized <T> T derived(java.util.function.Supplier<T> work) {
		if (derivedAt != shape) {
			derived = work.get();
			derivedAt = shape;
		}
		return (T) derived;
	}
	private final Map<UUID, Marker> markers = new LinkedHashMap<>();
	public static final int MAX_PLATFORMS = 500;
	private final Map<UUID, PlatformStrip> platforms = new LinkedHashMap<>();

	private final Map<UUID, Structure> structures = new java.util.LinkedHashMap<>();

	/** Tunnel linings and overhead wires. */
	public Map<UUID, Structure> structures() {
		return structures;
	}

	public Map<UUID, PlatformStrip> platforms() {
		return platforms;
	}
	private final Map<UUID, TrackCurve> curves = new HashMap<>();

	public Collection<TrackNode> nodes() {
		return Collections.unmodifiableCollection(nodes.values());
	}

	public Collection<TrackSegment> segments() {
		return Collections.unmodifiableCollection(segments.values());
	}

	public Collection<Marker> markers() {
		return Collections.unmodifiableCollection(markers.values());
	}

	public TrackNode node(UUID id) {
		return nodes.get(id);
	}

	public TrackSegment segment(UUID id) {
		return segments.get(id);
	}

	public TrackCurve curve(UUID segmentId) {
		return curves.computeIfAbsent(segmentId, id -> {
			TrackSegment segment = segments.get(id);
			return segment.curve(nodes.get(segment.a()), nodes.get(segment.b()));
		});
	}

	public List<TrackSegment> segmentsAt(UUID nodeId) {
		return segments.values().stream().filter(s -> s.a().equals(nodeId) || s.b().equals(nodeId)).toList();
	}

	/**
	 * The cant of a segment in mm. Laid as it suits: on plain line a little over a tenth of the gauge (150 mm on
	 * standard gauge), and on the pieces of a switch much less, as points are hardly canted.
	 */
	public int cantMm(TrackSegment segment) {
		if (segment.cant() >= 0) {
			return segment.cant();
		}
		boolean points = branches(segment, segment.a(), segment.sideA()) || branches(segment, segment.b(), segment.sideB());
		return (int) Math.round(RailStyle.gaugeMm(segment.rail()) * (points ? 0.04 : 0.105));
	}

	private boolean branches(TrackSegment segment, UUID node, int side) {
		for (TrackSegment other : segments.values()) {
			if (!other.id().equals(segment.id()) && (other.a().equals(node) && other.sideA() == side
					|| other.b().equals(node) && other.sideB() == side)) {
				return true;
			}
		}
		return false;
	}

	/** The sideways acceleration the cant takes up on each segment (m/s²), worked out once per shape of the track. */
	public double cantAccel(UUID segmentId) {
		Map<UUID, Double> all = derivedCant();
		return all.getOrDefault(segmentId, 0.0);
	}

	private Map<UUID, Double> cants;
	private int cantsAt = -1;

	private synchronized Map<UUID, Double> derivedCant() {
		if (cantsAt != shape) {
			Map<UUID, Double> all = new java.util.HashMap<>();
			for (TrackSegment segment : segments.values()) {
				// the rails bear some 70 mm further apart than the gauge between them
				all.put(segment.id(), 9.81 * cantMm(segment) / (RailStyle.gaugeMm(segment.rail()) + 70.0));
			}
			cants = all;
			cantsAt = shape;
		}
		return cants;
	}

	// loading only: no validation
	public void putNode(TrackNode node) {
		nodes.put(node.id(), node);
		curves.clear();
	}

	public void putSegment(TrackSegment segment) {
		if (!nodes.containsKey(segment.a()) || !nodes.containsKey(segment.b())) {
			throw new IllegalStateException("Segment " + segment.id() + " refers to a missing node");
		}
		shape++;
		segments.put(segment.id(), segment);
		curves.remove(segment.id());
	}

	public void putMarker(Marker marker) {
		if (!segments.containsKey(marker.segment())) {
			throw new IllegalStateException("Marker " + marker.id() + " refers to a missing segment");
		}
		markers.put(marker.id(), marker);
	}

	public void clear() {
		structures.clear();
		nodes.clear();
		shape++;
		segments.clear();
		markers.clear();
		curves.clear();
	}

	public TrackNode nearestNode(Vec point, double range) {
		TrackNode best = null;
		double bestDistance = range;
		for (TrackNode node : nodes.values()) {
			double d = node.position().distance(point);
			if (d <= bestDistance) {
				best = node;
				bestDistance = d;
			}
		}
		return best;
	}

	public Hit nearestSegment(Vec point, double range) {
		Hit best = null;
		for (UUID id : segments.keySet()) {
			TrackCurve curve = curve(id);
			double s = curve.closest(point);
			double d = curve.position(s).distance(point);
			if (d <= range && (best == null || d < best.distance())) {
				best = new Hit(id, s, d);
			}
		}
		return best;
	}

	public Marker nearestMarker(Vec point, double range) {
		Marker best = null;
		double bestDistance = range;
		for (Marker marker : markers.values()) {
			double d = curve(marker.segment()).position(marker.s()).distance(point);
			if (d <= bestDistance) {
				best = marker;
				bestDistance = d;
			}
		}
		return best;
	}

	/** Connects two anchors, splitting existing segments when needed. Nothing changes if it fails. */
	public TrackSegment connect(Anchor start, Anchor end, TrackLimits limits) throws TrackException {
		return connect(start, end, limits, RailStyle.NARROW);
	}

	public TrackSegment connect(Anchor start, Anchor end, TrackLimits limits, String rail) throws TrackException {
		TrackPlanner.Plan plan = TrackPlanner.plan(start, end, limits);
		if (plan.error() != null) {
			throw new TrackException(plan.error());
		}
		if (start.kind() == Anchor.Kind.NODE && end.kind() == Anchor.Kind.NODE) {
			for (TrackSegment s : segmentsAt(start.target())) {
				if (s.a().equals(end.target()) || s.b().equals(end.target())) {
					throw new TrackException(TrackError.DUPLICATE);
				}
			}
		}
		requireExists(start);
		requireExists(end);
		requireGauge(start, rail);
		requireGauge(end, rail);

		TrackNode a = resolve(start);
		TrackNode b = resolve(end);
		TrackSegment segment = new TrackSegment(UUID.randomUUID(), a.id(), plan.sideA(), plan.handleA(),
				b.id(), plan.sideB(), plan.handleB(), rail);
		putSegment(segment);
		return segment;
	}

	/** Track of another gauge cannot be joined on. */
	private void requireGauge(Anchor anchor, String rail) throws TrackException {
		List<TrackSegment> joined = switch (anchor.kind()) {
			case NODE -> segmentsAt(anchor.target());
			case SEGMENT -> List.of(segments.get(nearestSegment(anchor.position(), 0.05).segment()));
			case FREE -> List.of();
		};
		for (TrackSegment segment : joined) {
			if (RailStyle.gaugeMm(segment.rail()) != RailStyle.gaugeMm(rail)) {
				throw new TrackException(TrackError.GAUGE);
			}
		}
	}

	private void requireExists(Anchor anchor) throws TrackException {
		boolean ok = switch (anchor.kind()) {
			case NODE -> nodes.containsKey(anchor.target());
			case SEGMENT -> nearestSegment(anchor.position(), 0.05) != null;
			case FREE -> true;
		};
		if (!ok) {
			throw new TrackException(TrackError.NOT_FOUND);
		}
	}

	private TrackNode resolve(Anchor anchor) throws TrackException {
		switch (anchor.kind()) {
			case NODE:
				return nodes.get(anchor.target());
			case SEGMENT:
				// looked up by position: an earlier split may have replaced the target segment
				Hit hit = nearestSegment(anchor.position(), 0.05);
				return split(hit.segment(), hit.s());
			default:
				TrackNode node = new TrackNode(UUID.randomUUID(), anchor.position(), anchor.direction().normalize());
				putNode(node);
				return node;
		}
	}

	/** Splits a segment at s without changing its shape, and returns the new node. */
	public TrackNode split(UUID segmentId, double s) throws TrackException {
		TrackSegment old = segments.get(segmentId);
		if (old == null) {
			throw new TrackException(TrackError.NOT_FOUND);
		}
		TrackCurve curve = curve(segmentId);
		if (s < 0.5 || s > curve.length() - 0.5) {
			throw new TrackException(TrackError.TOO_CLOSE_TO_END);
		}
		// de Casteljau subdivision of the Bezier curve
		double t = curve.parameterAt(s);
		Vec[] p = curve.controlPoints();
		Vec p01 = p[0].lerp(p[1], t);
		Vec p12 = p[1].lerp(p[2], t);
		Vec p23 = p[2].lerp(p[3], t);
		Vec p012 = p01.lerp(p12, t);
		Vec p123 = p12.lerp(p23, t);
		Vec middle = p012.lerp(p123, t);

		TrackNode node = new TrackNode(UUID.randomUUID(), middle, p123.sub(p012).normalize());
		putNode(node);
		TrackSegment first = new TrackSegment(UUID.randomUUID(), old.a(), old.sideA(), old.handleA() * t,
				node.id(), -1, middle.distance(p012), old.rail(), old.cant());
		TrackSegment second = new TrackSegment(UUID.randomUUID(), node.id(), 1, middle.distance(p123),
				old.b(), old.sideB(), old.handleB() * (1 - t), old.rail(), old.cant());
		putSegment(first);
		putSegment(second);

		double firstLength = curve(first.id()).length();
		for (Marker marker : new ArrayList<>(markers.values())) {
			if (!marker.segment().equals(segmentId)) {
				continue;
			}
			if (marker.s() <= s) {
				markers.put(marker.id(), marker.moved(first.id(), Math.min(marker.s(), firstLength)));
			} else {
				double rest = Math.min(marker.s() - s, curve(second.id()).length());
				markers.put(marker.id(), marker.moved(second.id(), rest));
			}
		}
		shape++;
		segments.remove(segmentId);
		curves.remove(segmentId);
		return node;
	}

	/** Moves a node; markers keep their relative position. Fails if any curve breaks the limits. */
	public void moveNode(UUID nodeId, Vec position, TrackLimits limits) throws TrackException {
		TrackNode old = nodes.get(nodeId);
		if (old == null) {
			throw new TrackException(TrackError.NOT_FOUND);
		}
		TrackNode moved = new TrackNode(nodeId, position, old.direction());
		List<TrackSegment> updated = new ArrayList<>();
		Map<UUID, Double> ratios = new HashMap<>();
		for (TrackSegment segment : segmentsAt(nodeId)) {
			TrackNode oldA = nodes.get(segment.a());
			TrackNode oldB = nodes.get(segment.b());
			TrackNode newA = segment.a().equals(nodeId) ? moved : oldA;
			TrackNode newB = segment.b().equals(nodeId) ? moved : oldB;
			double scale = newA.position().distance(newB.position()) / oldA.position().distance(oldB.position());
			TrackSegment next = new TrackSegment(segment.id(), segment.a(), segment.sideA(), segment.handleA() * scale,
					segment.b(), segment.sideB(), segment.handleB() * scale, segment.rail(), segment.cant());
			TrackCurve curve = next.curve(newA, newB);
			if (newA.position().distance(newB.position()) < TrackPlanner.MIN_LENGTH) {
				throw new TrackException(TrackError.TOO_SHORT);
			}
			if (curve.minRadius() < limits.minRadius()) {
				throw new TrackException(TrackError.TOO_TIGHT);
			}
			if (curve.maxGradePermille() > limits.maxGradePermille()) {
				throw new TrackException(TrackError.TOO_STEEP);
			}
			updated.add(next);
			ratios.put(segment.id(), curve.length() / curve(segment.id()).length());
		}
		putNode(moved);
		updated.forEach(this::putSegment);
		for (Marker marker : new ArrayList<>(markers.values())) {
			Double ratio = ratios.get(marker.segment());
			if (ratio != null) {
				markers.put(marker.id(), marker.moved(marker.segment(), marker.s() * ratio));
			}
		}
	}

	/** Removes the segment, its markers and any node left without track. */
	public void removeSegment(UUID segmentId) {
		shape++;
		TrackSegment segment = segments.remove(segmentId);
		if (segment == null) {
			return;
		}
		curves.remove(segmentId);
		markers.values().removeIf(m -> m.segment().equals(segmentId));
		for (UUID nodeId : new UUID[] {segment.a(), segment.b()}) {
			if (segmentsAt(nodeId).isEmpty()) {
				nodes.remove(nodeId);
			}
		}
	}

	public Marker marker(UUID markerId) {
		return markers.get(markerId);
	}

	public void removeMarker(UUID markerId) {
		markers.remove(markerId);
	}
}

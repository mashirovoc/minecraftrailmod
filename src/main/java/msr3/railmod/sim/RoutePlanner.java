package msr3.railmod.sim;

import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.RouteMarker;
import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;

/** Shortest route over the track. At a node a train can only continue on the opposite side. */
public final class RoutePlanner {
	/** A segment travelled in one direction. */
	private record Edge(UUID segment, boolean forward) {
	}

	private record Entry(Edge edge, double distance) {
	}

	private RoutePlanner() {
	}

	private static UUID exitNode(TrackSegment segment, boolean forward) {
		return forward ? segment.b() : segment.a();
	}

	/** Segments reachable after leaving the edge, straightest first. */
	private static List<Edge> next(TrackNetwork network, Edge edge) {
		TrackSegment segment = network.segment(edge.segment());
		UUID node = exitNode(segment, edge.forward());
		int side = edge.forward() ? segment.sideB() : segment.sideA();
		TrackCurve curve = network.curve(segment.id());
		Vec heading = curve.tangent(edge.forward() ? curve.length() : 0).scale(edge.forward() ? 1 : -1);

		List<Edge> result = new ArrayList<>();
		Map<Edge, Double> turn = new HashMap<>();
		for (TrackSegment other : network.segmentsAt(node)) {
			if (other.id().equals(segment.id())) {
				continue;
			}
			boolean forward = other.a().equals(node);
			if ((forward ? other.sideA() : other.sideB()) != -side) {
				continue;
			}
			TrackCurve onward = network.curve(other.id());
			// compare where the branches have got to, since they all start out parallel
			double probe = Math.min(10, onward.length());
			Vec there = onward.position(forward ? probe : onward.length() - probe);
			Edge candidate = new Edge(other.id(), forward);
			turn.put(candidate, -there.sub(network.node(node).position()).normalize().dot(heading));
			result.add(candidate);
		}
		result.sort((a, b) -> Double.compare(turn.get(a), turn.get(b)));
		return result;
	}

	/**
	 * Route of a train centre from 'start' to the target marker, with 'margin' metres of
	 * extra track at both ends (half the train length). Null if there is none.
	 */
	public static Route plan(TrackNetwork network, RoutePoint start, Marker target, double margin) {
		return plan(network, start, List.of(target), margin);
	}

	/** As above, passing every target in order and ending at the last one. */
	public static Route plan(TrackNetwork network, RoutePoint start, List<? extends Marker> targets, double margin) {
		if (network.segment(start.segment()) == null || targets.isEmpty()) {
			return null;
		}
		List<Route.Span> body = new ArrayList<>();
		double length = 0;
		RoutePoint here = start;
		Edge last = null;
		for (int index = 0; index < targets.size(); index++) {
			Marker target = targets.get(index);
			if (index == targets.size() - 1 && target.direction() != MarkerDirection.BOTH && margin > 0) {
				// end with the front at the marker
				boolean forward = target.direction() == MarkerDirection.FORWARD;
				RoutePoint centre = stopPoint(network, target, forward, margin);
				if (centre == null) {
					return null;
				}
				// a depot is a place: trains come home from either side and stand on the same spot
				MarkerDirection arrival = target instanceof DepotMarker ? MarkerDirection.BOTH
						: centre.forward() ? MarkerDirection.FORWARD : MarkerDirection.BACKWARD;
				target = new RouteMarker(target.id(), centre.segment(), centre.s(), arrival, target.creator(), 0);
			}
			if (network.segment(target.segment()) == null) {
				return null;
			}
			List<Edge> edges = search(network, new Edge(here.segment(), here.forward()), here.s(), target);
			if (edges == null) {
				return null;
			}
			for (int i = 0; i < edges.size(); i++) {
				Edge edge = edges.get(i);
				TrackCurve curve = network.curve(edge.segment());
				double from = i == 0 ? here.s() : edge.forward() ? 0 : curve.length();
				double to = i == edges.size() - 1 ? target.s() : edge.forward() ? curve.length() : 0;
				body.add(new Route.Span(edge.segment(), curve, from, to));
				length += Math.abs(to - from);
			}
			last = edges.get(edges.size() - 1);
			here = new RoutePoint(last.segment(), target.s(), last.forward());
		}

		List<Route.Span> after = extend(network, last, here.s(), margin);
		List<Route.Span> before = extend(network, new Edge(start.segment(), !start.forward()), start.s(), margin);
		if (after == null || before == null) {
			return null;
		}
		List<Route.Span> spans = new ArrayList<>();
		double offset = 0;
		for (int i = before.size() - 1; i >= 0; i--) {
			Route.Span span = before.get(i);
			spans.add(new Route.Span(span.segment(), span.curve(), span.to(), span.from()));
			offset += span.length();
		}
		spans.addAll(body);
		spans.addAll(after);
		return new Route(spans, offset, length);
	}

	/** The track from a point on, as a train would run it, for laying things along. */
	public static Route ahead(TrackNetwork network, UUID segment, double s, boolean forward, double distance) {
		return from(network, new RoutePoint(segment, s, forward), distance);
	}

	/** The track ahead of a signal, in the direction it faces. */
	static Route from(TrackNetwork network, RoutePoint point, double distance) {
		TrackCurve curve = network.curve(point.segment());
		Route start = new Route(List.of(new Route.Span(point.segment(), curve, point.s(),
				point.forward() ? point.s() + 0.01 : point.s() - 0.01)), 0, 0);
		return lookahead(network, start, distance);
	}

	/**
	 * Where the centre of a train of half length 'half' stands at the marker, travelling
	 * 'forward'. A one-way marker is where the front stops, so the centre is half a train
	 * behind it; a two-way marker (older worlds) is where the centre stops. Null if the
	 * track behind ends first, or the marker does not face that way.
	 */
	public static RoutePoint stopPoint(TrackNetwork network, Marker marker, boolean forward, double half) {
		if (!RoutePoint.allows(marker, forward) || network.segment(marker.segment()) == null) {
			return null;
		}
		if (marker.direction() == MarkerDirection.BOTH || half <= 0) {
			return new RoutePoint(marker.segment(), marker.s(), forward);
		}
		List<Route.Span> behind = extend(network, new Edge(marker.segment(), !forward), marker.s(), half);
		if (behind == null) {
			return null;
		}
		Route.Span last = behind.get(behind.size() - 1);
		boolean heading = !(behind.size() == 1 ? !forward : last.forward());
		return new RoutePoint(last.segment(), last.to(), heading);
	}

	/** A route that goes nowhere: a train of half length 'half' standing at the point. */
	static Route standing(TrackNetwork network, RoutePoint point, double half) {
		Edge edge = new Edge(point.segment(), point.forward());
		List<Route.Span> after = extend(network, edge, point.s(), half);
		List<Route.Span> before = extend(network, new Edge(edge.segment(), !edge.forward()), point.s(), half);
		if (after == null || before == null) {
			return null;
		}
		List<Route.Span> spans = new ArrayList<>();
		double offset = 0;
		for (int i = before.size() - 1; i >= 0; i--) {
			Route.Span span = before.get(i);
			spans.add(new Route.Span(span.segment(), span.curve(), span.to(), span.from()));
			offset += span.length();
		}
		spans.addAll(after);
		return new Route(spans, offset, 0);
	}

	/** The route continued along the straightest track, as far as it goes up to 'distance'. */
	static Route lookahead(TrackNetwork network, Route route, double distance) {
		List<Route.Span> spans = new ArrayList<>(route.spans());
		Route.Span last = spans.get(spans.size() - 1);
		Edge edge = new Edge(last.segment(), last.forward());
		double from = last.to();
		double remaining = distance;
		while (remaining > 1e-6 && network.segment(edge.segment()) != null) {
			TrackCurve curve = network.curve(edge.segment());
			double used = Math.min(remaining, edge.forward() ? curve.length() - from : from);
			if (used > 1e-6) {
				spans.add(new Route.Span(edge.segment(), curve, from, edge.forward() ? from + used : from - used));
				remaining -= used;
			}
			if (remaining > 1e-6) {
				List<Edge> onward = next(network, edge);
				if (onward.isEmpty()) {
					break;
				}
				edge = onward.get(0);
				from = edge.forward() ? 0 : network.curve(edge.segment()).length();
			}
		}
		return new Route(spans, route.offset(), route.length());
	}

	/** Follows the straightest track for 'distance' metres; null if the track ends first. */
	private static List<Route.Span> extend(TrackNetwork network, Edge edge, double from, double distance) {
		List<Route.Span> spans = new ArrayList<>();
		double remaining = distance;
		while (true) {
			TrackCurve curve = network.curve(edge.segment());
			double available = edge.forward() ? curve.length() - from : from;
			double used = Math.min(remaining, available);
			spans.add(new Route.Span(edge.segment(), curve, from, edge.forward() ? from + used : from - used));
			remaining -= used;
			if (remaining <= 1e-6) {
				return spans;
			}
			List<Edge> onward = next(network, edge);
			if (onward.isEmpty()) {
				return null;
			}
			edge = onward.get(0);
			from = edge.forward() ? 0 : network.curve(edge.segment()).length();
		}
	}

	private static List<Edge> search(TrackNetwork network, Edge first, double s, Marker target) {
		if (first.segment().equals(target.segment()) && RoutePoint.allows(target, first.forward())
				&& (first.forward() ? target.s() > s + 0.5 : target.s() < s - 0.5)) {
			return List.of(first);
		}
		Map<Edge, Double> best = new HashMap<>();
		Map<Edge, Edge> previous = new HashMap<>();
		PriorityQueue<Entry> queue = new PriorityQueue<>((a, b) -> Double.compare(a.distance(), b.distance()));
		double startLength = network.curve(first.segment()).length();
		double toExit = first.forward() ? startLength - s : s;
		for (Edge edge : next(network, first)) {
			if (!allowed(network, edge)) {
				continue;
			}
			best.put(edge, toExit);
			queue.add(new Entry(edge, toExit));
		}
		while (!queue.isEmpty()) {
			Entry entry = queue.poll();
			Edge edge = entry.edge();
			if (entry.distance() > best.get(edge)) {
				continue;
			}
			if (edge.segment().equals(target.segment()) && RoutePoint.allows(target, edge.forward())) {
				List<Edge> path = new ArrayList<>();
				for (Edge e = edge; e != null; e = previous.get(e)) {
					path.add(e);
				}
				path.add(first);
				Collections.reverse(path);
				return path;
			}
			double through = entry.distance() + network.curve(edge.segment()).length();
			for (Edge onward : next(network, edge)) {
				if (allowed(network, onward) && through < best.getOrDefault(onward, Double.MAX_VALUE)) {
					best.put(onward, through);
					previous.put(onward, edge);
					queue.add(new Entry(onward, through));
				}
			}
		}
		return null;
	}

	/** False if a direction marker on the segment forbids travelling that way. */
	private static boolean allowed(TrackNetwork network, Edge edge) {
		for (Marker marker : network.markers()) {
			if (marker instanceof msr3.railmod.track.DirectionMarker one && one.segment().equals(edge.segment())
					&& one.direction() != MarkerDirection.BOTH && (one.direction() == MarkerDirection.FORWARD) != edge.forward()) {
				return false;
			}
		}
		return true;
	}

	/** Speed limit (km/h) in force where the point is, found by looking back along the track. */
	static int limitBehind(TrackNetwork network, RoutePoint point) {
		Edge back = new Edge(point.segment(), !point.forward());
		double from = point.s();
		double travelled = 0;
		while (travelled < 3000) {
			TrackCurve curve = network.curve(back.segment());
			if (curve == null) {
				break;
			}
			Integer found = null;
			double nearest = Double.MAX_VALUE;
			for (var marker : network.markers()) {
				if (marker instanceof msr3.railmod.track.SpeedMarker speed && speed.segment().equals(back.segment())
						&& RoutePoint.allows(speed, !back.forward())) {
					double d = back.forward() ? speed.s() - from : from - speed.s();
					if (d >= 0 && d < nearest) {
						nearest = d;
						found = speed.kmh();
					}
				}
			}
			if (found != null) {
				return found;
			}
			travelled += back.forward() ? curve.length() - from : from;
			List<Edge> onward = next(network, back);
			if (onward.isEmpty()) {
				break;
			}
			back = onward.get(0);
			from = back.forward() ? 0 : network.curve(back.segment()).length();
		}
		return Integer.MAX_VALUE;
	}
}

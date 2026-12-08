package msr3.railmod.sim;

import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.Vec;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The path of a train's centre from one stop to the next, as pieces of segments.
 * Distance u = 0 is the departure stop and u = length() the arrival stop; the pieces
 * extend beyond both ends so that the whole train always has track under it.
 * Curves are held by reference, so a running train survives edits to the network.
 */
public final class Route {
	/** Part of a segment travelled from distance 'from' to distance 'to' along its curve. */
	public record Span(UUID segment, TrackCurve curve, double from, double to) {
		public boolean forward() {
			return to >= from;
		}

		public double length() {
			return Math.abs(to - from);
		}
	}

	private final List<Span> spans;
	private final double[] starts;
	private final double offset;
	private final double length;

	/** offset is the distance from the first piece to u = 0. */
	Route(List<Span> spans, double offset, double length) {
		this.spans = List.copyOf(spans);
		this.offset = offset;
		this.length = length;
		this.starts = new double[spans.size() + 1];
		for (int i = 0; i < spans.size(); i++) {
			starts[i + 1] = starts[i] + spans.get(i).length();
		}
	}

	public double length() {
		return length;
	}

	public List<Span> spans() {
		return spans;
	}

	double offset() {
		return offset;
	}

	/** Distance u at which piece i begins. */
	public double startOf(int i) {
		return starts[i] - offset;
	}

	private int indexAt(double u) {
		double d = u + offset;
		for (int i = 0; i < spans.size(); i++) {
			if (d < starts[i + 1]) {
				return i;
			}
		}
		return spans.size() - 1;
	}

	private double curveDistance(int i, double u) {
		Span span = spans.get(i);
		double d = Math.max(0, Math.min(span.length(), u + offset - starts[i]));
		return span.forward() ? span.from() + d : span.from() - d;
	}

	public Vec position(double u) {
		int i = indexAt(u);
		return spans.get(i).curve().position(curveDistance(i, u));
	}

	public double radius(double u) {
		int i = indexAt(u);
		return spans.get(i).curve().radiusAt(curveDistance(i, u));
	}

	/** The point on the track at u, facing the direction of travel. */
	public RoutePoint point(double u) {
		int i = indexAt(u);
		return new RoutePoint(spans.get(i).segment(), curveDistance(i, u), spans.get(i).forward());
	}

	/** Distance u where the pieces end. */
	public double end() {
		return starts[spans.size()] - offset;
	}

	public List<UUID> segments() {
		List<UUID> result = new ArrayList<>();
		spans.forEach(span -> result.add(span.segment()));
		return result;
	}
}

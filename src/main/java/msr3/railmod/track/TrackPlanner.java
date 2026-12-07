package msr3.railmod.track;

/** Geometry shared by the server (placing) and the client (preview). */
public final class TrackPlanner {
	public static final double NODE_SNAP = 1.5;
	public static final double SEGMENT_SNAP = 1.2;
	public static final double MIN_LENGTH = 2;
	/** Free node headings snap to 16 compass directions so straight lines are easy. */
	private static final double YAW_STEP = 22.5;

	public record Plan(int sideA, double handleA, int sideB, double handleB, TrackCurve curve, TrackError error) {
	}

	private TrackPlanner() {
	}

	public static Anchor anchor(TrackNetwork network, Vec hit, double yaw) {
		TrackNode node = network.nearestNode(hit, NODE_SNAP);
		if (node != null) {
			return new Anchor(Anchor.Kind.NODE, node.position(), node.direction(), node.id());
		}
		TrackNetwork.Hit onTrack = network.nearestSegment(hit, SEGMENT_SNAP);
		if (onTrack != null) {
			TrackCurve curve = network.curve(onTrack.segment());
			if (onTrack.s() >= MIN_LENGTH && onTrack.s() <= curve.length() - MIN_LENGTH) {
				return new Anchor(Anchor.Kind.SEGMENT, curve.position(onTrack.s()), curve.tangent(onTrack.s()),
						onTrack.segment());
			}
		}
		Vec snapped = new Vec(Math.floor(hit.x()) + 0.5, hit.y(), Math.floor(hit.z()) + 0.5);
		return new Anchor(Anchor.Kind.FREE, snapped, Vec.fromYaw(Math.round(yaw / YAW_STEP) * YAW_STEP), null);
	}

	public static Plan plan(Anchor start, Anchor end, TrackLimits limits) {
		Vec chord = end.position().sub(start.position());
		double distance = chord.length();
		int sideA = start.direction().dot(chord) >= 0 ? 1 : -1;
		int sideB = end.direction().dot(chord) <= 0 ? 1 : -1;
		Vec departA = start.direction().scale(sideA);
		Vec departB = end.direction().scale(sideB);

		// handle length that approximates a circular arc for the total deflection
		double cos = Math.max(-1, Math.min(1, -departA.dot(departB)));
		double handle = 2 * distance / (3 * (1 + Math.cos(Math.acos(cos) / 2)));

		TrackCurve curve = new TrackCurve(start.position(),
				start.position().add(departA.scale(handle)),
				end.position().add(departB.scale(handle)),
				end.position());

		TrackError error = null;
		if (distance < MIN_LENGTH) {
			error = TrackError.TOO_SHORT;
		} else if (curve.minRadius() < limits.minRadius()) {
			error = TrackError.TOO_TIGHT;
		} else if (curve.maxGradePermille() > limits.maxGradePermille()) {
			error = TrackError.TOO_STEEP;
		}
		return new Plan(sideA, handle, sideB, handle, curve, error);
	}
}

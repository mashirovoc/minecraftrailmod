package msr3.railmod.track;

import java.util.UUID;

/**
 * Curve between two nodes. sideA/sideB (+1 or -1) say on which side of the node the
 * segment leaves; handleA/handleB are the Bezier handle lengths. Several segments on
 * the same side of one node form a switch.
 */
public record TrackSegment(UUID id, UUID a, int sideA, double handleA, UUID b, int sideB, double handleB,
		String rail) {
	public TrackSegment(UUID id, UUID a, int sideA, double handleA, UUID b, int sideB, double handleB) {
		this(id, a, sideA, handleA, b, sideB, handleB, RailStyle.NARROW);
	}

	public TrackCurve curve(TrackNode nodeA, TrackNode nodeB) {
		return new TrackCurve(
				nodeA.position(),
				nodeA.position().add(nodeA.direction().scale(sideA * handleA)),
				nodeB.position().add(nodeB.direction().scale(sideB * handleB)),
				nodeB.position());
	}
}

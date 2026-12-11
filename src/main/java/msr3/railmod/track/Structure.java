package msr3.railmod.track;

import java.util.List;
import java.util.UUID;

/**
 * Something built along the track and drawn smooth: a tunnel's lining or an overhead wire. path is the track's
 * middle, sampled about every metre. width and height are in metres; style depends on the kind (a tunnel's
 * shape: 0 box, 1 arch; a wire's mast side: 1 right, -1 left); spacing is the metres between masts or lamps.
 */
public record Structure(UUID id, Kind kind, List<Vec> path, double width, double height, int style, int spacing) {
	public enum Kind {
		TUNNEL, WIRE
	}

	/** How high a tunnel's ceiling is 'across' metres from the middle. */
	public double ceiling(double across) {
		if (style == 0) {
			return height;
		}
		double part = Math.min(1, Math.abs(across) / (width / 2));
		// walls stand straight to two thirds, then an arc closes over them
		double spring = height * 0.62;
		return spring + (height - spring) * Math.sqrt(Math.max(0, 1 - part * part));
	}
}

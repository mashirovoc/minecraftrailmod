package msr3.railmod.road;

import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;

import java.util.ArrayList;
import java.util.List;

/** Where a road crosses the railway. One crossing spans every track close behind one another. */
public final class Crossings {
	/** The middle of the tracks on the road, and half the distance from the first track to the last. */
	public record Site(Vec centre, double half) {
	}

	/** Tracks farther apart than this along the road get their own crossing. */
	private static final double GAP = 12;

	/** The crossing on this road near distance 'at', or null when no track crosses it there. */
	public static Site find(TrackNetwork rails, TrackCurve road, double at) {
		List<Double> tracks = new ArrayList<>();
		for (double s = Math.max(0, at - 30); s <= Math.min(road.length(), at + 30); s += 0.25) {
			if (rails.nearestSegment(road.position(s), 0.6) != null) {
				tracks.add(s);
			}
		}
		if (tracks.isEmpty()) {
			return null;
		}
		int nearest = 0;
		for (int i = 1; i < tracks.size(); i++) {
			if (Math.abs(tracks.get(i) - at) < Math.abs(tracks.get(nearest) - at)) {
				nearest = i;
			}
		}
		if (Math.abs(tracks.get(nearest) - at) > 8) {
			return null;
		}
		int first = nearest;
		int last = nearest;
		while (first > 0 && tracks.get(first) - tracks.get(first - 1) <= GAP) {
			first--;
		}
		while (last + 1 < tracks.size() && tracks.get(last + 1) - tracks.get(last) <= GAP) {
			last++;
		}
		double from = tracks.get(first);
		double to = tracks.get(last);
		return new Site(road.position((from + to) / 2), (to - from) / 2);
	}

	private Crossings() {
	}
}

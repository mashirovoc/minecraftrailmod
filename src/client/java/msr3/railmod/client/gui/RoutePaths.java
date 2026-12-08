package msr3.railmod.client.gui;

import msr3.railmod.client.ClientTrack;
import msr3.railmod.schedule.Stop;
import msr3.railmod.sim.Route;
import msr3.railmod.sim.RoutePlanner;
import msr3.railmod.sim.RoutePoint;
import msr3.railmod.track.Marker;
import msr3.railmod.track.TrackNetwork;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** The track a stop list takes, one leg per pair of entries, as the trains would find it. */
final class RoutePaths {
	/** from is the index of the entry the leg starts at; route is null if there is none. */
	record Leg(int from, Route route) {
	}

	private RoutePaths() {
	}

	static List<Leg> legs(List<Stop> stops, Function<UUID, Marker> lookup) {
		TrackNetwork network = ClientTrack.NETWORK;
		List<Leg> legs = new ArrayList<>();
		RoutePoint here = null;
		for (int i = 1; i < stops.size(); i++) {
			Marker from = lookup.apply(stops.get(i - 1).platform());
			Marker to = lookup.apply(stops.get(i).platform());
			Route best = null;
			if (from != null && to != null) {
				// a train can only turn round where it stops, as in the timetable calculation
				List<RoutePoint> starts = here != null && stops.get(i - 1).pass() ? List.of(here)
						: here != null ? List.of(here, here.reversed()) : List.of(
						new RoutePoint(from.segment(), from.s(), true), new RoutePoint(from.segment(), from.s(), false));
				for (RoutePoint start : starts) {
					Route route = RoutePlanner.plan(network, start, to, 0);
					if (route != null && (best == null || route.length() < best.length())) {
						best = route;
						if (here != null) {
							break;
						}
					}
				}
			}
			legs.add(new Leg(i - 1, best));
			here = best == null ? null : best.point(best.length());
		}
		return legs;
	}
}

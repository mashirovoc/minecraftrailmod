package msr3.railmod.sim;

import msr3.railmod.net.RideInfoPayload;
import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.Stop;
import msr3.railmod.station.StationInfo;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.StationMarker;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** What to tell those riding a train about it, worked out from the timetable. */
final class RideInfo {
	private RideInfo() {
	}

	/** Null if the train is bound for no station. On no trip of the timetable, only the next stop is told. 'carries' are the other formations coupled into it. */
	static RideInfoPayload of(NetworkData data, Train train, UUID formation, Set<UUID> carries) {
		var network = data.network();
		if (!(network.marker(train.currentStop()) instanceof StationMarker next)) {
			return null;
		}
		double now = TrainManager.clock().at(Instant.now()).seconds();
		// the trip it is on: the latest of its own to have set out that still has this stop on its way
		Service service = null;
		Departure trip = null;
		int at = -1;
		boolean standing = train.phase() == Train.Phase.DOORS_OPEN || train.phase() == Train.Phase.DOORS_CLOSING;
		// a trip that only begins at the next stop is not the one being run on the way there
		boolean begun = false;
		for (Service candidate : data.services().values()) {
			List<Stop> stops = candidate.stops().stream().filter(s -> !s.pass()).toList();
			for (Departure departure : candidate.departures()) {
				if (!departure.formation().equals(formation) || departure.time() > now + 120) {
					continue;
				}
				for (int i = 0; i < stops.size(); i++) {
					if (network.marker(stops.get(i).platform()) instanceof StationMarker s && s.station().equals(next.station())
							&& s.platform().equals(next.platform())) {
						boolean under = i > 0 || standing;
						if (trip == null || under && !begun || under == begun && departure.time() > trip.time()) {
							service = candidate;
							trip = departure;
							at = i;
							begun = under;
						}
						break;
					}
				}
			}
		}
		int late = (int) Math.max(0, Math.round(train.delay()));
		if (service == null) {
			return new RideInfoPayload("", 0, "", standing, List.of(next.station()), next.platform(), late);
		}
		List<String> names = new ArrayList<>();
		if (!service.deadhead()) {
			List<Stop> stops = service.stops().stream().filter(s -> !s.pass()).toList();
			for (int i = at; i < stops.size(); i++) {
				if (network.marker(stops.get(i).platform()) instanceof StationMarker s && !s.stabling()) {
					names.add(s.station());
				}
			}
		}
		String destination = StationInfo.destination(data, service.stops());
		for (Service other : data.services().values()) {
			for (Departure half : other.departures()) {
				if (half.with().equals(trip.id()) && carries.contains(half.formation())) {
					String end = StationInfo.destination(data, other.stops());
					if (!end.isEmpty() && !destination.contains(end)) {
						destination += "・" + end;
					}
				}
			}
		}
		return new RideInfoPayload(service.deadhead() ? "回送" : service.type(), service.typeColor(),
				service.deadhead() ? "" : destination, standing, names, next.platform(), late);
	}
}

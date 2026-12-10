package msr3.railmod.road;

import java.util.List;
import java.util.UUID;

/** Bus stop markers in the order a bus calls at them, and the seconds between buses when departures are made in a run. */
public record BusRoute(UUID id, String name, List<UUID> stops, int interval) {
}

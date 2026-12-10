package msr3.railmod.road;

import java.util.UUID;

/** A bus leaving its depot for one run of a route; time in seconds of the day. */
public record BusDeparture(UUID id, int time, UUID route, UUID bus) {
}

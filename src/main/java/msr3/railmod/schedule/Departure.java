package msr3.railmod.schedule;

import java.util.UUID;

/** time is seconds of the service day (may exceed 24 h). */
public record Departure(UUID id, int time, UUID formation) {
}

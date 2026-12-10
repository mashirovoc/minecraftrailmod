package msr3.railmod.road;

import java.util.UUID;

/** One bus registered at a depot: its fleet name and the pack vehicle it is ("" for the plain one). */
public record BusUnit(UUID id, String name, String vehicle, UUID depot) {
}

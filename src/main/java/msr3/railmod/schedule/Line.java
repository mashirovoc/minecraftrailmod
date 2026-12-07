package msr3.railmod.schedule;

import java.util.List;
import java.util.UUID;

/** A named, coloured list of stations (SPEC §7.1). The path trains take belongs to services. */
public record Line(UUID id, int version, String name, String symbol, int color, List<String> stations) {
}

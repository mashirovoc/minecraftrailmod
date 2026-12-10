package msr3.railmod.track;

import java.util.List;
import java.util.UUID;

/**
 * A platform laid along the track: its two edges as points a metre or so apart (at the height of the rail), and
 * how high above them its top is. inner is the edge by the track.
 */
public record PlatformStrip(UUID id, List<Vec> inner, List<Vec> outer, double height) {
}

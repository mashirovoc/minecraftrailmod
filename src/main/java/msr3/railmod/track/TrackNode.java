package msr3.railmod.track;

import java.util.UUID;

/** End or junction point. Every connected segment is tangent to the node's direction. */
public record TrackNode(UUID id, Vec position, Vec direction) {
}

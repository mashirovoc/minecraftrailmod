package msr3.railmod.track;

import java.util.UUID;

/**
 * Where a new segment starts or ends: an existing node, a point on an existing
 * segment (which will be split), or a new free node.
 */
public record Anchor(Kind kind, Vec position, Vec direction, UUID target) {
	public enum Kind {
		NODE, SEGMENT, FREE
	}
}

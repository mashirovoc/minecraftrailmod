package msr3.railmod.track;

import msr3.railmod.rtm.RtmPacks;

/**
 * Which rail a segment is drawn with: "" is the built-in 1067 mm rail, "1435" the
 * built-in standard gauge, anything else a rail type from a pack.
 */
public final class RailStyle {
	public static final String NARROW = "";
	public static final String STANDARD = "1435";

	private RailStyle() {
	}

	public static int gaugeMm(String style) {
		if (style.equals(STANDARD)) {
			return 1435;
		}
		var rail = RtmPacks.rails().get(style);
		if (rail != null) {
			return rail.gaugeMm();
		}
		// a pack that is not installed here: go by its name
		return style.contains("1435") ? 1435 : 1067;
	}
}

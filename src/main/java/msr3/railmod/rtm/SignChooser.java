package msr3.railmod.rtm;

import java.util.List;

/** Picks the destination sign of a vehicle for a trip, from sign names written as "type_destination". */
public final class SignChooser {
	/** The number of the sign for this type and destination, or -1 when the vehicle has none for that place. */
	public static int choose(List<String> names, String type, String destination) {
		String place = plain(destination);
		int best = -1;
		int score = 0;
		for (int i = 0; i < names.size(); i++) {
			int split = names.get(i).indexOf('_');
			if (split < 0 || !plain(names.get(i).substring(split + 1)).equals(place)) {
				continue;
			}
			String kind = names.get(i).substring(0, split);
			int now = kind.equals(type) ? 3 : kind.contains(type) ? 2 : 1;
			if (now > score) {
				best = i;
				score = now;
			}
		}
		return best;
	}

	/** Station names come with or without the company's name in front. */
	private static String plain(String name) {
		return name.strip().replaceFirst("^京成", "").replaceFirst("駅$", "");
	}

	private SignChooser() {
	}
}

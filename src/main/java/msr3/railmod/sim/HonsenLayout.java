package msr3.railmod.sim;

import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.RouteMarker;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Keikyu main line from Sengakuji to Kawasaki with the airport line from Kamata, after the real track plans,
 * shortened. Towards Kawasaki (down) is east (+x) on the track at z = 0; up is at z = 4, track centres 4 m apart as
 * on the real line (3 m of track and 1 m between); they spread only about the island platforms of the two termini.
 * Stations with passing loops have them at z = -8 and z = 12.
 *
 * <p>Sengakuji and Haneda Airport are terminals with an island between two tracks; Shinagawa has three tracks;
 * Samezu, Heiwajima, Kamata and Kawasaki have four; the others two side platforms. The depot lies behind Sengakuji,
 * the stabling siding beyond Kawasaki. Door sides are those of the track's own direction: a platform on the north
 * of its track is LEFT.
 */
public final class HonsenLayout {
	public static final String[] NAMES = {"泉岳寺", "品川", "北品川", "新馬場", "青物横丁", "鮫洲", "立会川", "大森海岸", "平和島",
			"大森町", "梅屋敷", "京急蒲田", "雑色", "六郷土手", "京急川崎"};
	public static final String[] READINGS = {"せんがくじ", "しながわ", "きたしながわ", "しんばんば", "あおものよこちょう", "さめず", "たちあいがわ",
			"おおもりかいがん", "へいわじま", "おおもりまち", "うめやしき", "けいきゅうかまた", "ぞうしき", "ろくごうどて", "けいきゅうかわさき"};
	public static final String[] ROMAJI = {"Sengakuji", "Shinagawa", "Kita-Shinagawa", "Shinbamba", "Aomono-yokocho", "Samezu",
			"Tachiaigawa", "Omorikaigan", "Heiwajima", "Omorimachi", "Umeyashiki", "Keikyu Kamata", "Zoshiki", "Rokugodote",
			"Keikyu Kawasaki"};
	public static final String AIRPORT = "羽田空港";
	public static final String SIDING = "留置線";

	/** Where the up line, its passing loop and the down loop lie. */
	private static final int UP = 4;
	private static final int UP_LOOP = 12;
	/** The up line at the island terminus of Sengakuji. */
	private static final int UP_SENGAKUJI = 16;

	/** Extra room between Sengakuji and Shinagawa, for Shinagawa's two sidings. */
	private static final int SIDINGS_GAP = 500;
	public static final String SHINAGAWA_SIDING = "品川留置線";

	/** From one station's middle to the next. */
	public static final int SPACING = 640;
	static final int SENGAKUJI = 0;
	static final int SHINAGAWA = 1;
	static final int KAMATA = 11;
	static final int KAWASAKI = 14;
	/** One island in the middle, the passing tracks outside. */
	static final int SAMEZU = 5;
	private static final int[] FOUR = {8, KAMATA, KAWASAKI};

	/** How far before a station's middle its block signal stands. */
	private static final int BLOCK = 194;
	/** From the middle of Samezu: where the down line begins to swing out, and where it has done so. */
	private static final int SWING_END = 390;
	private static final int SWUNG = 170;
	/** How far before the end of a platform its own signal stands. */
	private static final int FRONT = 14;
	private static final int THROAT = 230;
	private static final int TURNOUT = 86;
	private static final int MIDDLE = 54;
	/** Half a platform for twelve cars, and for the six of a local. */
	private static final int HALF = 120;
	private static final int SHORT_HALF = 60;
	/** Tachiaigawa: the airport expresses stop there too, eight cars. */
	private static final int TACHIAIGAWA = 6;
	private static final int EIGHT_HALF = 80;
	/** Where expresses stop (sengakuji, shinagawa, aomono-yokocho, heiwajima, kamata, kawasaki): twelve cars long. */
	private static final int[] LONG = {SENGAKUJI, SHINAGAWA, 4, 8, KAMATA, KAWASAKI};

	/** The middle of the airport station, and where its two tracks lie. */
	public static final int HANEDA_X = centre(KAMATA) + 1900;
	/** Half the airport platforms: eight cars. */
	private static final int HANEDA_HALF = 80;
	public static final int HANEDA_DOWN = -48;
	public static final int HANEDA_UP = -32;
	/** The airport line away from its station: track centres 4 m apart. */
	private static final int NEAR_DOWN = -42;
	private static final int NEAR_UP = -38;

	/** How high the airport line passes over the main line, m. */
	private static final double FLYOVER = 12;

	/** Where the line to the airport leaves and joins the main line, east of Kamata. */
	private static final int BRANCH = centre(KAMATA) + THROAT + 60;

	public static final List<KeikyuLayout.Platform> PLATFORMS = platforms();

	public static int centre(int station) {
		return station * SPACING + (station > SENGAKUJI ? SIDINGS_GAP : 0);
	}

	/** Half the length of a station's platforms. */
	public static int half(int station) {
		for (int s : LONG) {
			if (s == station) {
				return HALF;
			}
		}
		return station == TACHIAIGAWA ? EIGHT_HALF : SHORT_HALF;
	}

	private static boolean four(int station) {
		for (int f : FOUR) {
			if (f == station) {
				return true;
			}
		}
		return false;
	}

	private static List<KeikyuLayout.Platform> platforms() {
		List<KeikyuLayout.Platform> list = new ArrayList<>();
		for (int i = 0; i < NAMES.length; i++) {
			int c = centre(i);
			int h = half(i);
			if (i == SENGAKUJI) {
				list.add(new KeikyuLayout.Platform(NAMES[i], c - h, c + h, 2, 14));
			} else if (i == SAMEZU) {
				list.add(new KeikyuLayout.Platform(NAMES[i], c - h, c + h, -8, -2));
			} else {
				list.add(new KeikyuLayout.Platform(NAMES[i], c - h, c + h, -6, -2));
				list.add(new KeikyuLayout.Platform(NAMES[i], c - h, c + h, 6, 10));
			}
		}
		list.add(new KeikyuLayout.Platform(AIRPORT, HANEDA_X - HANEDA_HALF, HANEDA_X + HANEDA_HALF, HANEDA_DOWN + 2, HANEDA_UP - 2));
		return List.copyOf(list);
	}

	private record Straight(double z, double x0, double x1, TrackSegment segment) {
	}

	private final TrackNetwork network;
	private final Vec origin;
	private final UUID creator;
	private final String rail;
	private final TrackLimits limits = new TrackLimits(20, 60);
	private final List<Straight> straights = new ArrayList<>();
	/**
	 * The marks routes are made of, by name: "station/platform" where a full train's front stops,
	 * "station/platform/mid" where a short one does, "station/down" and "station/up" to run through by.
	 */
	private final Map<String, UUID> marks = new LinkedHashMap<>();

	private HonsenLayout(TrackNetwork network, Vec origin, UUID creator, String rail) {
		this.network = network;
		this.origin = origin;
		this.creator = creator;
		this.rail = rail;
	}

	/** Lays the track with its markers and returns the marks by name. */
	public static Map<String, UUID> build(TrackNetwork network, Vec origin, UUID creator, String rail) throws TrackException {
		HonsenLayout l = new HonsenLayout(network, origin, creator, rail);
		l.sengakuji();
		for (int i = 1; i < NAMES.length; i++) {
			l.station(i);
		}
		l.airport();
		l.siding();
		l.marks.put("depot/bay", l.depot(UP_LOOP, centre(SHINAGAWA) + 50, "品川車庫"));
		// where the four cars that come up from the airport start
		l.marks.put("depot/airport", l.depot(HANEDA_UP, HANEDA_X, "羽田車庫"));
		l.marks.put("depot/set", l.depot(-8, centre(SHINAGAWA) - 500, "品川増結車庫"));
		l.marks.put("depot/siding", l.depot(0, centre(SHINAGAWA) - 500, "品川留置車庫"));
		return l.marks;
	}

	private void sengakuji() throws TrackException {
		MarkerDirection east = MarkerDirection.FORWARD;
		MarkerDirection west = MarkerDirection.BACKWARD;
		lay(-720, 0, 160, 0);
		lay(160, 0, 300, 0);
		// the depot's two tracks, spreading about the island and drawing together again beyond it
		lay(-720, UP, -300, UP);
		lay(-300, UP, -170, UP_SENGAKUJI);
		lay(-170, UP_SENGAKUJI, 150, UP_SENGAKUJI);
		lay(150, UP_SENGAKUJI, 280, UP);
		lay(280, UP, 300, UP);
		// a crossover, for leaving from either side
		lay(300, 0, 380, 0);
		lay(300, UP, 380, UP);
		lay(300, 0, 380, UP);
		lay(300, UP, 380, 0);
		marks.put("depot", depot(0, -420, "泉岳寺車庫1"));
		marks.put("depot2", depot(UP, -420, "泉岳寺車庫2"));
		platform(NAMES[0] + "/1", 0, 0, MarkerDirection.BOTH, NAMES[0], "1", HALF * 2, DoorSide.RIGHT);
		platform(NAMES[0] + "/2", UP_SENGAKUJI, 0, MarkerDirection.BOTH, NAMES[0], "2", HALF * 2, DoorSide.LEFT);
		signal(0, -310, east);
		signal(UP, -310, east);
		for (int z : new int[] {0, UP_SENGAKUJI}) {
			signal(z, HALF + 6, east);
			signal(z, -HALF - 8, west);
		}
	}

	/** One station with the track that leads to it from the one before. */
	private void station(int i) throws TrackException {
		MarkerDirection east = MarkerDirection.FORWARD;
		MarkerDirection west = MarkerDirection.BACKWARD;
		int c = centre(i);
		String name = NAMES[i];
		int w = c - THROAT;
		int e = c + THROAT;
		int before = i == 1 ? 380 : centre(i - 1) + THROAT;
		if (i - 1 == KAMATA) {
			// the airport line leaves and joins here
			for (int z : new int[] {0, UP}) {
				lay(before, z, BRANCH, z);
				lay(BRANCH, z, w, z);
			}
		} else if (i == SHINAGAWA) {
			// the down line swings out to pass the sidings, which lie between the two lines
			lay(before, 0, before + 70, -12);
			lay(before + 70, -12, c - 320, -12);
			lay(c - 320, -12, w, 0);
			lay(before, UP, w, UP);
		} else if (i - 1 == SHINAGAWA) {
			// a crossover south of Shinagawa
			for (int z : new int[] {0, UP}) {
				lay(before, z, before + 80, z);
				lay(before + 80, z, w, z);
			}
			lay(before, 0, before + 80, UP);
			lay(before, UP, before + 80, 0);
		} else {
			// about Samezu the down line begins to swing out well before the station, and is back well after it
			lay(i - 1 == SAMEZU ? centre(SAMEZU) + SWING_END : before, 0, i == SAMEZU ? c - SWING_END : w, 0);
			lay(before, UP, w, UP);
		}
		if (i == SAMEZU) {
			samezu(c);
			return;
		}
		lay(w, 0, e, 0);
		lay(w, UP, e, UP);
		if (four(i)) {
			lay(w, 0, w + TURNOUT, -8);
			lay(w + TURNOUT, -8, e - TURNOUT, -8);
			lay(e - TURNOUT, -8, e, 0);
		}
		if (four(i)) {
			lay(w, UP, w + TURNOUT, UP_LOOP);
		}
		if (four(i) || i == SHINAGAWA) {
			lay(w + TURNOUT, UP_LOOP, e - TURNOUT, UP_LOOP);
			lay(e - TURNOUT, UP_LOOP, e, UP);
		}
		if (i == SHINAGAWA) {
			sidings(c);
		}

		if (four(i)) {
			stops(i, "1", -8, east, DoorSide.RIGHT);
			stops(i, "2", 0, east, DoorSide.LEFT);
			stops(i, "3", UP, west, DoorSide.RIGHT);
			stops(i, "4", UP_LOOP, west, DoorSide.LEFT);
			signal(-8, c + HALF + 6, east);
			signal(UP_LOOP, c - HALF - 6, west);
		} else if (i == SHINAGAWA) {
			stops(i, "1", 0, east, DoorSide.LEFT);
			stops(i, "2", UP, west, DoorSide.RIGHT);
			// the third platform is a bay, open to the south only: trains turn back in it
			platform(name + "/3", UP_LOOP, c, MarkerDirection.BOTH, name, "3", HALF * 2, DoorSide.LEFT);
			marks.put(name + "/3/mid", marks.get(name + "/3"));
			signal(UP_LOOP, c + HALF + 6, east);
		} else {
			stops(i, "1", 0, east, DoorSide.LEFT);
			stops(i, "2", UP, west, DoorSide.RIGHT);
		}
		signal(0, c + HALF + 6, east);
		signal(UP, c - HALF - 6, west);
		if (four(i) || i == SHINAGAWA) {
			// where trains come back from the sidings (Shinagawa from the north, Kawasaki from the south) there is no home
			// signal inside the junction: one waiting there would stand across the other line. They wait at the siding's
			// own signal, and others at the one before.
			if (i != SHINAGAWA) {
				signal(0, c - HALF - 40, east);
			}
			if (i != SHINAGAWA && i != KAWASAKI && i != KAMATA) {
				signal(UP, c + HALF + 40, west);
			}
		} else {
			// a block signal half-way from one station to the next
			signal(0, c - BLOCK, east);
			signal(UP, c + BLOCK, west);
		}
		if (i == KAMATA + 1) {
			// the home signal of Kamata from the south, beyond the junction of the airport line: a train waiting there
			// leaves the junction free for one coming off the branch
			signal(UP, centre(KAMATA) + THROAT + 90, west);
		}
		if (i == SHINAGAWA + 1) {
			// the home signal of Shinagawa from the south, beyond its crossover
			signal(UP, centre(SHINAGAWA) + THROAT + 90, west);
		}
		if (i == SHINAGAWA) {
			// the long way round the sidings
			signal(-12, 600, east);
			signal(UP, 600, west);
			// into Sengakuji: a train waits beyond its crossover, not inside it, in the way of one going out
			signal(UP, 390, west);
		}
		// a signal just before every platform; not on the up side of the junctions, where a train waiting at it would
		// stand across the points and stop the whole line
		boolean junction = i == SHINAGAWA || i == KAMATA || i == KAWASAKI;
		if (four(i)) {
			front(i, -8, east);
			if (!junction) {
				front(i, UP_LOOP, west);
			}
		}
		front(i, 0, east);
		if (!junction) {
			front(i, UP, west);
		}
		// where a train turns back: one mark in the middle of the platform, run from either way
		through(name + "/down", 0, c, east);
		through(name + "/up", UP, c, west);
	}

	/** A signal for the way given, a few metres before the platform on the track at z. */
	private void front(int i, double z, MarkerDirection way) {
		signal(z, centre(i) - (way == MarkerDirection.FORWARD ? 1 : -1) * (half(i) + FRONT), way);
	}

	/**
	 * Two sidings between the lines north of Shinagawa, joined to each other: one leads out to the down line, one to
	 * the up line, both at Shinagawa; towards Sengakuji they end.
	 */
	private void sidings(int c) throws TrackException {
		int w = c - THROAT;
		int end = 460;
		int x0 = c - 390;
		int x1 = c - 310;
		for (int z : new int[] {-4, 0}) {
			lay(end, z, x0, z);
			lay(x0, z, x1, z);
		}
		lay(x1, -4, w, 0);
		lay(x1, 0, w, UP);
		lay(x0, -4, x1, 0);
		lay(x0, 0, x1, -4);
		// a third for the four cars of the limited express, which wait a long while: the trains turning back pass them by
		lay(end, -8, x0, -8);
		lay(x0, -8, x1, -8);
		lay(x1, -8, w, 0);
		Straight third = at(-8, c - 500);
		UUID own = named(SHINAGAWA_SIDING + "/3");
		network.putMarker(new StationMarker(own, third.segment().id(), c - 500 - third.x0(), MarkerDirection.BOTH, SHINAGAWA_SIDING,
				"3", HALF, DoorSide.RIGHT, creator, 0, true));
		marks.put(SHINAGAWA_SIDING + "/3", own);
		signal(-8, c - 400, MarkerDirection.FORWARD);
		for (int n = 1; n <= 2; n++) {
			int z = n == 1 ? -4 : 0;
			Straight s = at(z, c - 500);
			UUID id = named(SHINAGAWA_SIDING + "/" + n);
			network.putMarker(new StationMarker(id, s.segment().id(), c - 500 - s.x0(), MarkerDirection.BOTH, SHINAGAWA_SIDING,
					Integer.toString(n), HALF, DoorSide.RIGHT, creator, 0, true));
			marks.put(SHINAGAWA_SIDING + "/" + n, id);
			signal(z, c - 400, MarkerDirection.FORWARD);
		}
	}

	/**
	 * Samezu: the locals stop either side of one island, on tracks that leave the lines; the lines themselves pass
	 * outside them, the down one swinging well out to make the room.
	 */
	private void samezu(int c) throws TrackException {
		MarkerDirection east = MarkerDirection.FORWARD;
		MarkerDirection west = MarkerDirection.BACKWARD;
		String name = NAMES[SAMEZU];
		int w = c - THROAT;
		int e = c + THROAT;
		// long gentle curves for the line that passes outside: 16 m aside over 220 m, a radius of some 750 m
		int out = c - SWING_END;
		int in = c + SWING_END;
		lay(out, 0, c - SWUNG, -16);
		lay(c - SWUNG, -16, c + SWUNG, -16);
		lay(c + SWUNG, -16, in, 0);
		lay(c - SWUNG, -16, w + 150, -10);
		lay(w + 150, -10, e - 150, -10);
		lay(e - 150, -10, c + SWUNG, -16);
		lay(w, UP, w + 40, UP);
		lay(w + 40, UP, e - 40, UP);
		lay(e - 40, UP, e, UP);
		lay(w + 40, UP, w + 150, 0);
		lay(w + 150, 0, e - 150, 0);
		lay(e - 150, 0, e - 40, UP);
		stops(SAMEZU, "1", -10, east, DoorSide.RIGHT);
		stops(SAMEZU, "2", 0, west, DoorSide.LEFT);
		signal(-10, c + SHORT_HALF + 6, east);
		signal(0, c - SHORT_HALF - 6, west);
		signal(-16, c + HALF + 6, east);
		signal(0, out - 10, east);
		signal(UP, c + BLOCK + 6, west);
		signal(UP, c - HALF - 6, west);
		front(SAMEZU, -10, east);
		front(SAMEZU, 0, west);
		through(name + "/down", -16, c, east);
		through(name + "/up", UP, c, west);
	}

	/**
	 * The stop marks of a platform: for a full train at its far end, for a short one in the middle. A platform for six
	 * cars has the one mark, under both names.
	 */
	private void stops(int i, String number, double z, MarkerDirection direction, DoorSide doors) {
		int way = direction == MarkerDirection.FORWARD ? 1 : -1;
		String station = NAMES[i];
		String key = station + "/" + number;
		platform(key + "/mid", z, centre(i) + way * MIDDLE, direction, station, number, half(i) * 2, doors);
		if (half(i) > SHORT_HALF) {
			platform(key, z, centre(i) + way * half(i), direction, station, number, half(i) * 2, doors);
		} else {
			marks.put(key, marks.get(key + "/mid"));
		}
	}

	/**
	 * The airport line: towards the airport it leaves the down line and runs off to the north; back from it, it climbs
	 * beside the line, crosses above both mains on the level of its viaduct and comes down to join the up line. A crossover before the two-track
	 * terminus lets a train leave from either side.
	 */
	private void airport() throws TrackException {
		int b = BRANCH;
		lay(b, 0, b + 130, -24);
		// the same towards the airport: straight out of platform 1 of Kamata, clear of one leaving for Kawasaki from 2
		lay(centre(KAMATA) + THROAT - TURNOUT, -8, b + 130, -24);
		lay(b + 130, -24, b + 290, NEAR_DOWN);
		// the way back, from the up line outwards: aside, up, across above everything, and down again
		climb(b, 0, UP, b + 100, 0, 14);
		// and a way of its own into platform 4 of Kamata, so that a train from the airport need not wait for one on the up
		// line: the four cars that are coupled in platform 3 still come in by way of the up line
		lay(centre(KAMATA) + THROAT - TURNOUT, UP_LOOP, b + 100, 14);
		climb(b + 100, 0, 14, b + 450, FLYOVER, 14);
		climb(b + 450, FLYOVER, 14, b + 610, FLYOVER, -14);
		climb(b + 610, FLYOVER, -14, b + 960, 0, NEAR_UP);
		int x0 = HANEDA_X - 390;
		int x1 = x0 + 80;
		int wide = x0 + 220;
		int end = HANEDA_X + HANEDA_HALF + 60;
		lay(b + 290, NEAR_DOWN, x0, NEAR_DOWN);
		lay(b + 960, NEAR_UP, x0, NEAR_UP);
		// a crossover while they are still close, then apart for the island
		lay(x0, NEAR_DOWN, x1, NEAR_DOWN);
		lay(x0, NEAR_UP, x1, NEAR_UP);
		lay(x0, NEAR_DOWN, x1, NEAR_UP);
		lay(x0, NEAR_UP, x1, NEAR_DOWN);
		lay(x1, NEAR_DOWN, wide, HANEDA_DOWN);
		lay(x1, NEAR_UP, wide, HANEDA_UP);
		lay(wide, HANEDA_DOWN, end, HANEDA_DOWN);
		lay(wide, HANEDA_UP, end, HANEDA_UP);
		platform(AIRPORT + "/1", HANEDA_DOWN, HANEDA_X, MarkerDirection.BOTH, AIRPORT, "1", HANEDA_HALF * 2, DoorSide.RIGHT);
		platform(AIRPORT + "/2", HANEDA_UP, HANEDA_X, MarkerDirection.BOTH, AIRPORT, "2", HANEDA_HALF * 2, DoorSide.LEFT);
		for (int z : new int[] {HANEDA_DOWN, HANEDA_UP}) {
			signal(z, HANEDA_X - HANEDA_HALF - 8, MarkerDirection.BACKWARD);
		}
		signal(NEAR_DOWN, x0 - 10, MarkerDirection.FORWARD);
		signal(NEAR_UP, x0 - 10, MarkerDirection.FORWARD);
		signal(NEAR_DOWN, b + 320, MarkerDirection.FORWARD);
		signal(NEAR_UP, b + 970, MarkerDirection.BACKWARD);
		signal(NEAR_DOWN, b + 620, MarkerDirection.FORWARD);
		signal(NEAR_DOWN, b + 920, MarkerDirection.FORWARD);
		signal(NEAR_UP, x0 - 20, MarkerDirection.BACKWARD);
		signal(14, b + 150, MarkerDirection.BACKWARD);
		signal(14, b + 440, MarkerDirection.BACKWARD);
	}

	/**
	 * Beyond Kawasaki: the two lines run on into two sidings with a crossover before them, so that a train that ends
	 * at Kawasaki goes on into either, turns there and comes back to the up platforms.
	 */
	private void siding() throws TrackException {
		int e = centre(KAWASAKI) + THROAT;
		int from = e + 120;
		for (int z : new int[] {0, UP}) {
			lay(e, z, e + 40, z);
			lay(e + 40, z, from, z);
			lay(from, z, e + 440, z);
		}
		lay(e + 40, 0, from, UP);
		lay(e + 40, UP, from, 0);
		for (int n = 1; n <= 2; n++) {
			int z = n == 1 ? 0 : UP;
			Straight s = at(z, e + 280);
			UUID id = named(SIDING + "/" + n);
			network.putMarker(new StationMarker(id, s.segment().id(), e + 280 - s.x0(), MarkerDirection.BOTH, SIDING,
					Integer.toString(n), HALF, DoorSide.RIGHT, creator, 0, true));
			marks.put(SIDING + "/" + n, id);
			signal(z, from + 10, MarkerDirection.BACKWARD);
		}
	}

	private Anchor anchor(double x, double y, double z) {
		Vec at = origin.add(new Vec(x, y, z));
		var node = network.nearestNode(at, 0.1);
		return node != null ? new Anchor(Anchor.Kind.NODE, node.position(), node.direction(), node.id())
				: new Anchor(Anchor.Kind.FREE, at, new Vec(1, 0, 0), null);
	}

	private void lay(double x0, double z0, double x1, double z1) throws TrackException {
		TrackSegment segment = network.connect(anchor(x0, 0, z0), anchor(x1, 0, z1), limits, rail);
		if (z0 == z1) {
			straights.add(new Straight(z0, x0, x1, segment));
		}
	}

	/** A piece that rises or falls on its way: from (x0, ground, z0) to (x1, y1, z1). */
	private void climb(double x0, double z0Height, double z0, double x1, double y1, double z1) throws TrackException {
		TrackSegment segment = network.connect(anchor(x0, z0Height, z0), anchor(x1, y1, z1), limits, rail);
		if (z0 == z1) {
			straights.add(new Straight(z0, x0, x1, segment));
		}
	}

	private Straight at(double z, double x) {
		for (Straight s : straights) {
			if (s.z() == z && x >= s.x0() + 2 && x <= s.x1() - 2) {
				return s;
			}
		}
		throw new IllegalStateException("no straight track at z=" + z + " x=" + x);
	}

	/** The id of a mark of this layout: the same in every world, from its name. */
	private static UUID named(String key) {
		return UUID.nameUUIDFromBytes(("honsen:" + key).getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}

	private void signal(double z, double x, MarkerDirection direction) {
		Straight s = at(z, x);
		network.putMarker(new SignalMarker(UUID.randomUUID(), s.segment().id(), x - s.x0(), direction, creator, 0));
	}

	private void platform(String key, double z, double x, MarkerDirection direction, String station, String number,
			int length, DoorSide doors) {
		Straight s = at(z, x);
		UUID id = named(key);
		network.putMarker(new StationMarker(id, s.segment().id(), x - s.x0(), direction, station, number, length, doors,
				creator, 0));
		marks.put(key, id);
	}

	private void through(String key, double z, double x, MarkerDirection direction) {
		Straight s = at(z, x);
		UUID id = named(key);
		network.putMarker(new RouteMarker(id, s.segment().id(), x - s.x0(), direction, creator, 0));
		marks.put(key, id);
	}

	private UUID depot(double z, double x, String name) {
		Straight s = at(z, x);
		UUID id = named("depot:" + name);
		network.putMarker(new DepotMarker(id, s.segment().id(), x - s.x0(), MarkerDirection.FORWARD, name, 12, creator, 0,
				240));
		return id;
	}
}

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
 * shortened. Towards Kawasaki (down) is east (+x) on the track at z = 0; up is at z = 16. Stations with passing
 * loops have them at z = -8 and z = 24.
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

	/** From one station's middle to the next. */
	public static final int SPACING = 640;
	static final int SENGAKUJI = 0;
	static final int SHINAGAWA = 1;
	static final int KAMATA = 11;
	static final int KAWASAKI = 14;
	private static final int[] FOUR = {5, 8, KAMATA, KAWASAKI};

	private static final int THROAT = 230;
	private static final int TURNOUT = 86;
	private static final int MIDDLE = 54;
	/** Half a platform for twelve cars, and for the six of a local. */
	private static final int HALF = 120;
	private static final int SHORT_HALF = 60;
	/** Where expresses stop (sengakuji, shinagawa, aomono-yokocho, heiwajima, kamata, kawasaki): twelve cars long. */
	private static final int[] LONG = {SENGAKUJI, SHINAGAWA, 4, 8, KAMATA, KAWASAKI};

	/** The middle of the airport station, and where its two tracks lie. */
	public static final int HANEDA_X = centre(KAMATA) + 1600;
	/** Half the airport platforms: eight cars. */
	private static final int HANEDA_HALF = 80;
	public static final int HANEDA_DOWN = -48;
	public static final int HANEDA_UP = -32;

	/** How high the airport line passes over the main line, m. */
	private static final double FLYOVER = 9;

	/** Where the line to the airport leaves and joins the main line, east of Kamata. */
	private static final int BRANCH = centre(KAMATA) + THROAT + 60;

	public static final List<KeikyuLayout.Platform> PLATFORMS = platforms();

	public static int centre(int station) {
		return station * SPACING;
	}

	/** Half the length of a station's platforms. */
	public static int half(int station) {
		for (int s : LONG) {
			if (s == station) {
				return HALF;
			}
		}
		return SHORT_HALF;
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
			} else {
				list.add(new KeikyuLayout.Platform(NAMES[i], c - h, c + h, -6, -2));
				list.add(new KeikyuLayout.Platform(NAMES[i], c - h, c + h, 18, 22));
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
		return l.marks;
	}

	private void sengakuji() throws TrackException {
		MarkerDirection east = MarkerDirection.FORWARD;
		MarkerDirection west = MarkerDirection.BACKWARD;
		for (int z : new int[] {0, 16}) {
			lay(-720, z, 160, z);
			lay(160, z, 280, z);
			lay(280, z, 300, z);
		}
		lay(160, 0, 280, 16);
		lay(160, 16, 280, 0);
		marks.put("depot", depot(0, -420, "泉岳寺車庫1"));
		marks.put("depot2", depot(16, -420, "泉岳寺車庫2"));
		platform(NAMES[0] + "/1", 0, 0, MarkerDirection.BOTH, NAMES[0], "1", HALF * 2, DoorSide.RIGHT);
		platform(NAMES[0] + "/2", 16, 0, MarkerDirection.BOTH, NAMES[0], "2", HALF * 2, DoorSide.LEFT);
		for (int z : new int[] {0, 16}) {
			signal(z, -200, east);
			signal(z, HALF + 6, east);
			signal(z, -HALF - 8, west);
		}
		signal(0, 290, west);
		signal(16, 290, west);
	}

	/** One station with the track that leads to it from the one before. */
	private void station(int i) throws TrackException {
		MarkerDirection east = MarkerDirection.FORWARD;
		MarkerDirection west = MarkerDirection.BACKWARD;
		int c = centre(i);
		String name = NAMES[i];
		int w = c - THROAT;
		int e = c + THROAT;
		int before = i == 1 ? 300 : centre(i - 1) + THROAT;
		if (i - 1 == KAMATA) {
			// the airport line leaves and joins here
			for (int z : new int[] {0, 16}) {
				lay(before, z, BRANCH, z);
				lay(BRANCH, z, w, z);
			}
		} else {
			lay(before, 0, w, 0);
			lay(before, 16, w, 16);
		}
		lay(w, 0, e, 0);
		lay(w, 16, e, 16);
		if (four(i)) {
			lay(w, 0, w + TURNOUT, -8);
			lay(w + TURNOUT, -8, e - TURNOUT, -8);
			lay(e - TURNOUT, -8, e, 0);
		}
		if (four(i) || i == SHINAGAWA) {
			lay(w, 16, w + TURNOUT, 24);
			lay(w + TURNOUT, 24, e - TURNOUT, 24);
			lay(e - TURNOUT, 24, e, 16);
		}

		if (four(i)) {
			stops(i, "1", -8, east, DoorSide.RIGHT);
			stops(i, "2", 0, east, DoorSide.LEFT);
			stops(i, "3", 16, west, DoorSide.RIGHT);
			stops(i, "4", 24, west, DoorSide.LEFT);
			signal(-8, c + HALF + 6, east);
			signal(24, c - HALF - 6, west);
		} else if (i == SHINAGAWA) {
			stops(i, "1", 0, east, DoorSide.LEFT);
			stops(i, "2", 16, west, DoorSide.RIGHT);
			stops(i, "3", 24, west, DoorSide.LEFT);
			signal(24, c - HALF - 6, west);
		} else {
			stops(i, "1", 0, east, DoorSide.LEFT);
			stops(i, "2", 16, west, DoorSide.RIGHT);
		}
		signal(0, c + HALF + 6, east);
		signal(16, c - HALF - 6, west);
		if (four(i) || i == SHINAGAWA) {
			signal(0, c - HALF - 40, east);
			signal(16, c + HALF + 40, west);
		}
		through(name + "/down", 0, c, east);
		through(name + "/up", 16, c, west);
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
		if (half(i) == HALF) {
			platform(key, z, centre(i) + way * HALF, direction, station, number, HALF * 2, doors);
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
		lay(b + 130, -24, b + 290, HANEDA_DOWN);
		// the way back, from the up line outwards: aside, up, across above everything, and down again
		climb(b, 0, 16, b + 100, 0, 26);
		climb(b + 100, 0, 26, b + 360, FLYOVER, 26);
		climb(b + 360, FLYOVER, 26, b + 520, FLYOVER, -14);
		climb(b + 520, FLYOVER, -14, b + 760, 0, HANEDA_UP);
		int x0 = HANEDA_X - 390;
		int x1 = HANEDA_X - 270;
		int end = HANEDA_X + HANEDA_HALF + 60;
		lay(b + 290, HANEDA_DOWN, x0, HANEDA_DOWN);
		lay(b + 760, HANEDA_UP, x0, HANEDA_UP);
		for (int z : new int[] {HANEDA_DOWN, HANEDA_UP}) {
			lay(x0, z, x1, z);
			lay(x1, z, end, z);
		}
		lay(x0, HANEDA_DOWN, x1, HANEDA_UP);
		lay(x0, HANEDA_UP, x1, HANEDA_DOWN);
		platform(AIRPORT + "/1", HANEDA_DOWN, HANEDA_X, MarkerDirection.BOTH, AIRPORT, "1", HANEDA_HALF * 2, DoorSide.RIGHT);
		platform(AIRPORT + "/2", HANEDA_UP, HANEDA_X, MarkerDirection.BOTH, AIRPORT, "2", HANEDA_HALF * 2, DoorSide.LEFT);
		for (int z : new int[] {HANEDA_DOWN, HANEDA_UP}) {
			signal(z, HANEDA_X - HANEDA_HALF - 8, MarkerDirection.BACKWARD);
			signal(z, x0 - 10, MarkerDirection.FORWARD);
		}
		signal(HANEDA_DOWN, b + 320, MarkerDirection.FORWARD);
		signal(HANEDA_UP, b + 790, MarkerDirection.BACKWARD);
	}

	/** Beyond Kawasaki: in from the down line to a siding between the two, and out onto the up line. */
	private void siding() throws TrackException {
		int e = centre(KAWASAKI) + THROAT;
		lay(e, 0, e + 2, 0);
		lay(e, 16, e + 2, 16);
		lay(e + 2, 0, e + 46, 8);
		lay(e + 2, 16, e + 46, 8);
		lay(e + 46, 8, e + 440, 8);
		marks.put("yard", depot(8, e + 420, SIDING));
		Straight s = at(8, e + 250);
		UUID id = UUID.randomUUID();
		network.putMarker(new StationMarker(id, s.segment().id(), e + 250 - s.x0(), MarkerDirection.BOTH, SIDING, "1", HALF,
				DoorSide.RIGHT, creator, 0, true));
		marks.put(SIDING, id);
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
		network.connect(anchor(x0, z0Height, z0), anchor(x1, y1, z1), limits, rail);
	}

	private Straight at(double z, double x) {
		for (Straight s : straights) {
			if (s.z() == z && x >= s.x0() + 2 && x <= s.x1() - 2) {
				return s;
			}
		}
		throw new IllegalStateException("no straight track at z=" + z + " x=" + x);
	}

	private void signal(double z, double x, MarkerDirection direction) {
		Straight s = at(z, x);
		network.putMarker(new SignalMarker(UUID.randomUUID(), s.segment().id(), x - s.x0(), direction, creator, 0));
	}

	private void platform(String key, double z, double x, MarkerDirection direction, String station, String number,
			int length, DoorSide doors) {
		Straight s = at(z, x);
		UUID id = UUID.randomUUID();
		network.putMarker(new StationMarker(id, s.segment().id(), x - s.x0(), direction, station, number, length, doors,
				creator, 0));
		marks.put(key, id);
	}

	private void through(String key, double z, double x, MarkerDirection direction) {
		Straight s = at(z, x);
		UUID id = UUID.randomUUID();
		network.putMarker(new RouteMarker(id, s.segment().id(), x - s.x0(), direction, creator, 0));
		marks.put(key, id);
	}

	private UUID depot(double z, double x, String name) {
		Straight s = at(z, x);
		UUID id = UUID.randomUUID();
		network.putMarker(new DepotMarker(id, s.segment().id(), x - s.x0(), MarkerDirection.FORWARD, name, 12, creator, 0,
				240));
		return id;
	}
}

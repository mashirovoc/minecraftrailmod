package msr3.railmod.sim;

import msr3.railmod.schedule.Stop;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class HonsenLayoutTest {
	private static final TimetableCalculator.Settings SETTINGS = new TimetableCalculator.Settings(20, 0.05, 1.0);

	private final TrackNetwork network = new TrackNetwork();
	private final Map<String, UUID> marks;

	HonsenLayoutTest() throws TrackException {
		marks = HonsenLayout.build(network, new Vec(0, 0, 0.5), UUID.randomUUID(), "");
	}

	/** A route through these marks can be run by a twelve-car train; "~" marks a place run through. */
	private void runs(String what, String... names) {
		List<Stop> stops = new ArrayList<>();
		for (String name : names) {
			boolean pass = name.startsWith("~");
			UUID mark = marks.get(pass ? name.substring(1) : name);
			assertNotNull(mark, "no mark " + name);
			stops.add(new Stop(mark, pass, pass ? 0 : -1, -1));
		}
		// each leg between stops by itself first, to say which one has no way
		int from = 0;
		for (int i = 1; i < stops.size(); i++) {
			if (stops.get(i).pass()) {
				continue;
			}
			List<Stop> leg = new ArrayList<>(stops.subList(from, i + 1));
			assertNotNull(TimetableCalculator.calculate(network, leg, 216, SETTINGS),
					what + ": no way from " + names[from] + " to " + names[i]);
			from = i;
		}
		assertNotNull(TimetableCalculator.calculate(network, stops, 216, SETTINGS), what);
	}

	@Test
	void theLocalRunsBothWays() {
		List<String> down = new ArrayList<>();
		List<String> up = new ArrayList<>();
		for (int i = 1; i < HonsenLayout.NAMES.length; i++) {
			down.add(HonsenLayout.NAMES[i] + "/1/mid");
			up.add(0, HonsenLayout.NAMES[i] + (i == 8 || i == 11 || i == 14 ? "/4/mid" : "/2/mid"));
		}
		runs("local down", down.toArray(String[]::new));
		runs("local up", up.toArray(String[]::new));
	}

	@Test
	void theAirportTrainsRunBothWays() {
		runs("down to the airport", "泉岳寺/1", "品川/1", "~北品川/down", "京急蒲田/2", "羽田空港/1");
		runs("up from the airport", "羽田空港/2", "京急蒲田/3", "品川/2", "泉岳寺/2");
		runs("either airport platform", "京急蒲田/1", "羽田空港/2", "京急蒲田/4");
	}

	@Test
	void theExpressesReachKawasakiAndTheSiding() {
		runs("limited down", "泉岳寺/1", "品川/1", "京急蒲田/2", "京急川崎/2");
		runs("limited up", "京急川崎/3", "京急蒲田/3", "品川/2", "泉岳寺/2");
		runs("rapid", "品川/1", "~鮫洲/down", "~平和島/down", "京急川崎/2");
		for (String siding : new String[] {"留置線/1", "留置線/2"}) {
			for (String in : new String[] {"京急川崎/1", "京急川崎/2"}) {
				runs("into " + siding, in, siding);
			}
			for (String out : new String[] {"京急川崎/3", "京急川崎/4"}) {
				runs("out of " + siding, siding, out);
			}
		}
	}

	/** Where one track passes over another there is room for a train under it. */
	@Test
	void bridgesAreHighEnough() {
		record At(msr3.railmod.track.TrackSegment segment, Vec point) {
		}
		List<At> points = new ArrayList<>();
		for (var segment : network.segments()) {
			var curve = network.curve(segment.id());
			for (double s = 0; s <= curve.length(); s += 1) {
				points.add(new At(segment, curve.position(s)));
			}
		}
		for (At high : points) {
			if (high.point().y() < 0.5) {
				continue;
			}
			for (At low : points) {
				var a = high.segment();
				var b = low.segment();
				// pieces that join one another are one track
				if (a.a().equals(b.a()) || a.a().equals(b.b()) || a.b().equals(b.a()) || a.b().equals(b.b()) || a.id().equals(b.id())) {
					continue;
				}
				double across = Math.hypot(high.point().x() - low.point().x(), high.point().z() - low.point().z());
				double over = high.point().y() - low.point().y();
				if (across < 3.5 && over > 0.1) {
					org.junit.jupiter.api.Assertions.assertTrue(over >= 7,
							"only " + over + " m above the track at x=" + low.point().x() + " z=" + low.point().z());
				}
			}
		}
	}

	@Test
	void shinagawaTurnsBackAndStables() {
		runs("in from the south and out again", "京急川崎/4", "品川/3", "北品川/1/mid");
		for (String siding : new String[] {"品川留置線/1", "品川留置線/2"}) {
			runs("into " + siding, "品川/2", siding);
			runs("out of " + siding, siding, "品川/1");
		}
		runs("the four cars out of their own siding", "品川留置線/3", "品川/1");
		// neither the third platform nor the sidings reach Sengakuji
		for (String from : new String[] {"品川/3", "品川留置線/1", "品川留置線/2"}) {
			org.junit.jupiter.api.Assertions.assertNull(TimetableCalculator.calculate(network,
					List.of(new Stop(marks.get(from), false, -1, -1), new Stop(marks.get("泉岳寺/2"), false, -1, -1)), 72, SETTINGS), from);
		}
	}

	/** The four cars of the limited express join at Shinagawa and leave at Kamata, and the other way round. */
	@Test
	void theFourCarsShareTheMiddleOfTheRoute() {
		var down = Coupling.middle(network, at("泉岳寺/2", "品川/1", "京急蒲田/2", "京急川崎/2"),
				at("品川留置線/1", "品川/1", "京急蒲田/2", "羽田空港/1"));
		org.junit.jupiter.api.Assertions.assertEquals(new Coupling.Middle("品川", "1", "京急蒲田", "2"), down);
		var up = Coupling.middle(network, at("京急川崎/3", "京急蒲田/3", "品川/2", "泉岳寺/2"),
				at("羽田空港/2", "京急蒲田/3", "品川/2", "品川留置線/2"));
		org.junit.jupiter.api.Assertions.assertEquals(new Coupling.Middle("京急蒲田", "3", "品川", "2"), up);
		// a route shared at an end is not a middle stretch
		org.junit.jupiter.api.Assertions.assertNull(Coupling.middle(network, at("泉岳寺/1", "品川/1", "京急蒲田/2"),
				at("泉岳寺/1", "品川/1", "青物横丁/1")));
	}

	private List<Stop> at(String... names) {
		return java.util.Arrays.stream(names).map(n -> new Stop(marks.get(n), false, -1, -1)).toList();
	}

	@Test
	void theDepotsFeedSengakuji() {
		for (String[] way : new String[][] {{"depot", "泉岳寺/1"}, {"depot2", "泉岳寺/2"}}) {
			var train = Train.dispatch(network, new msr3.railmod.vehicle.Formation(UUID.randomUUID(), "t", 12, marks.get(way[0])),
					List.of(new Train.Call(marks.get(way[1]), List.of(), 1e9), Train.Call.at(marks.get(way[0]))),
					new Train.Settings(20, 10, 1.0));
			assertNotNull(train, "no way out of " + way[0]);
		}
	}
}

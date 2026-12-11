package msr3.railmod.people;

import msr3.railmod.sim.Train;
import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.CarEntity;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Passengers: they come in at entrances, walk the lines to a place to wait, board trains that stop there, ride
 * (only counted), get off further on and walk out. Busier mornings and evenings; a crowd holds the doors.
 */
public final class Crowd {
	private static final int MOST = 120;
	private static final double NEAR = 96;
	private static final double STEP = 0.065;

	private enum State {
		TO_WAIT, WAITING, BOARDING, LEAVING
	}

	private static final class Person {
		PassengerEntity entity;
		State state;
		final List<Vec> way = new ArrayList<>();
		UUID wait;
		UUID train;
		double speed;
	}

	private static final class Level {
		final List<Person> people = new ArrayList<>();
		/** Fraction of a person due at each entrance. */
		final Map<UUID, Double> due = new HashMap<>();
		/** People riding each train, by formation. */
		final Map<UUID, Integer> aboard = new HashMap<>();
		/** The stop each train last let people off at. */
		final Map<UUID, Integer> alighted = new HashMap<>();
	}

	private static final Map<ServerLevel, Level> LEVELS = new WeakHashMap<>();
	private static final Random RANDOM = new Random();

	private Crowd() {
	}

	static void register() {
		ServerTickEvents.END_WORLD_TICK.register(Crowd::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> LEVELS.clear());
	}

	/** How many people are aboard a train. */
	public static int aboard(ServerLevel level, UUID formation) {
		Level state = LEVELS.get(level);
		return state == null ? 0 : state.aboard.getOrDefault(formation, 0);
	}

	private static void tick(ServerLevel level) {
		long now = level.getGameTime();
		WalkGraph graph = WalkData.get(level).graph();
		if (graph.nodes().isEmpty()) {
			return;
		}
		if (now % 10 == 0) {
			show(level, graph);
		}
		Level state = LEVELS.computeIfAbsent(level, l -> new Level());
		if (now % 20 == 0) {
			arrive(level, graph, state);
		}
		if (now % 10 == 5) {
			board(level, graph, state);
			alight(level, graph, state);
		}
		walk(level, state);
	}

	private static boolean near(ServerLevel level, Vec at) {
		return level.players().stream().anyMatch(p -> Math.hypot(p.getX() - at.x(), p.getZ() - at.z()) < NEAR);
	}

	/** Dots along the lines for whoever holds one of the walking tools. */
	private static void show(ServerLevel level, WalkGraph graph) {
		for (ServerPlayer player : level.players()) {
			if (!(player.getMainHandItem().getItem() instanceof WalkItem)) {
				continue;
			}
			for (WalkGraph.Node node : graph.nodes().values()) {
				Vec a = node.position();
				if (Math.hypot(player.getX() - a.x(), player.getZ() - a.z()) > 40) {
					continue;
				}
				int colour = node.kind() == WalkGraph.Kind.ENTRANCE ? 0x30E060
						: node.kind() == WalkGraph.Kind.WAIT ? 0xFFA020 : 0x40C0FF;
				level.sendParticles(player, new DustParticleOptions(colour, 1.6f), true, false, a.x(), a.y() + 0.4, a.z(), 3, 0.1, 0.1, 0.1, 0);
				for (UUID other : graph.next(node.id())) {
					Vec b = graph.nodes().get(other).position();
					int dots = (int) Math.ceil(a.distance(b));
					for (int i = 1; i < dots; i++) {
						Vec p = a.lerp(b, (double) i / dots);
						level.sendParticles(player, new DustParticleOptions(0x40C0FF, 0.7f), true, false, p.x(), p.y() + 0.15, p.z(), 1, 0, 0, 0, 0);
					}
				}
			}
		}
	}

	private static Person make(ServerLevel level, Level state, Vec at) {
		if (state.people.size() >= MOST || !level.isPositionEntityTicking(net.minecraft.core.BlockPos.containing(at.x(), at.y(), at.z()))) {
			return null;
		}
		Person person = new Person();
		person.entity = new PassengerEntity(People.PASSENGER, level);
		person.entity.setSkin(RANDOM.nextInt(1 << 16));
		person.entity.moveTo(at.x(), at.y(), at.z(), RANDOM.nextFloat() * 360, 0);
		person.speed = STEP * (0.85 + RANDOM.nextDouble() * 0.4);
		level.addFreshEntity(person.entity);
		state.people.add(person);
		return person;
	}

	private static void arrive(ServerLevel level, WalkGraph graph, Level state) {
		double busy = WalkGraph.busy(TrainManager.clock().at(java.time.Instant.now()).seconds());
		List<WalkGraph.Node> waits = graph.nodes().values().stream().filter(n -> n.kind() == WalkGraph.Kind.WAIT).toList();
		if (waits.isEmpty()) {
			return;
		}
		for (WalkGraph.Node entrance : graph.nodes().values()) {
			if (entrance.kind() != WalkGraph.Kind.ENTRANCE || !near(level, entrance.position())) {
				continue;
			}
			double due = state.due.merge(entrance.id(), entrance.rate() * busy / 60, Double::sum);
			while (due >= 1) {
				due--;
				WalkGraph.Node wait = waits.get(RANDOM.nextInt(waits.size()));
				var way = graph.way(entrance.id(), wait.id());
				Person person = way.isEmpty() ? null : make(level, state, entrance.position());
				if (person != null) {
					person.state = State.TO_WAIT;
					person.wait = wait.id();
					way.forEach(n -> person.way.add(n.position()));
					// people do not all stand on the same spot
					person.way.add(wait.position().add(new Vec(RANDOM.nextDouble() * 1.6 - 0.8, 0, RANDOM.nextDouble() * 1.6 - 0.8)));
				}
			}
			state.due.put(entrance.id(), due);
		}
	}

	private static StationMarker platform(TrackNetwork network, Vec at) {
		StationMarker best = null;
		double distance = 40;
		for (var marker : network.markers()) {
			if (marker instanceof StationMarker s && !s.stabling() && network.curve(s.segment()) != null) {
				double d = network.curve(s.segment()).position(s.s()).distance(at);
				if (d < distance) {
					best = s;
					distance = d;
				}
			}
		}
		return best;
	}

	private static boolean calls(TrackNetwork network, Train train, StationMarker platform) {
		return !train.shunting() && train.phase() == Train.Phase.DOORS_OPEN && network.marker(train.currentStop()) instanceof StationMarker s
				&& s.station().equals(platform.station()) && s.platform().equals(platform.platform());
	}

	private static List<Vec3> doors(ServerLevel level, Train train) {
		List<Vec3> doors = new ArrayList<>();
		for (CarEntity car : TrainManager.cars(level, train.formation().id())) {
			doors.addAll(car.doorSpots());
		}
		return doors;
	}

	/** Waiting people make for the nearest door of a train standing at their platform, and hold it while they do. */
	private static void board(ServerLevel level, WalkGraph graph, Level state) {
		TrackNetwork network = NetworkData.get(level).network();
		List<Train> trains = TrainManager.trains(level);
		Map<UUID, List<Vec3>> doors = new HashMap<>();
		for (Person person : state.people) {
			if (person.state != State.WAITING) {
				if (person.state == State.BOARDING) {
					trains.stream().filter(t -> t.formation().id().equals(person.train)).forEach(t -> t.hold(1));
				}
				continue;
			}
			WalkGraph.Node wait = graph.nodes().get(person.wait);
			StationMarker platform = wait == null ? null : platform(network, wait.position());
			if (platform == null) {
				continue;
			}
			for (Train train : trains) {
				if (!calls(network, train, platform)) {
					continue;
				}
				Vec3 at = person.entity.position();
				Vec3 door = doors.computeIfAbsent(train.formation().id(), k -> doors(level, train)).stream()
						.filter(d -> d.distanceTo(at) < 24).min((a, b) -> Double.compare(a.distanceTo(at), b.distanceTo(at))).orElse(null);
				if (door != null) {
					person.state = State.BOARDING;
					person.train = train.formation().id();
					person.way.clear();
					person.way.add(new Vec(door.x, at.y, door.z));
					train.hold(1);
					break;
				}
			}
		}
	}

	/** Some of those aboard get off at each station that has a way out, and walk to an entrance. */
	private static void alight(ServerLevel level, WalkGraph graph, Level state) {
		TrackNetwork network = NetworkData.get(level).network();
		double busy = WalkGraph.busy(TrainManager.clock().at(java.time.Instant.now()).seconds());
		for (Train train : TrainManager.trains(level)) {
			UUID id = train.formation().id();
			if (train.shunting() || train.phase() != Train.Phase.DOORS_OPEN || Integer.valueOf(train.reached()).equals(state.alighted.get(id))
					|| !(network.marker(train.currentStop()) instanceof StationMarker stop)) {
				continue;
			}
			List<Vec3> doors = doors(level, train);
			if (doors.isEmpty()) {
				continue;
			}
			state.alighted.put(id, train.reached());
			var exits = graph.nodes().values().stream().filter(n -> n.kind() == WalkGraph.Kind.ENTRANCE).toList();
			if (exits.isEmpty()) {
				continue;
			}
			int riding = state.aboard.getOrDefault(id, 0);
			// those counted aboard, and some who got on where nobody watched
			int leaving = Math.min(40, (int) Math.round(riding * 0.35 + RANDOM.nextDouble() * 4 * busy));
			state.aboard.put(id, Math.max(0, riding - leaving));
			for (int i = 0; i < leaving; i++) {
				Vec3 door = doors.get(RANDOM.nextInt(doors.size()));
				Vec from = new Vec(door.x, door.y, door.z);
				WalkGraph.Node first = graph.nearest(from, 10);
				StationMarker platform = first == null ? null : platform(network, first.position());
				if (platform == null || !platform.station().equals(stop.station())) {
					continue;
				}
				var way = exits.stream().map(e -> graph.way(first.id(), e.id())).filter(w -> !w.isEmpty())
						.min((a, b) -> Integer.compare(a.size(), b.size())).orElse(List.of());
				double ground = Floor.at(level, from.x(), from.y(), from.z());
				Person person = way.isEmpty() ? null
						: make(level, state, new Vec(from.x(), Double.isNaN(ground) ? first.position().y() : ground, from.z()));
				if (person != null) {
					person.state = State.LEAVING;
					way.forEach(n -> person.way.add(n.position()));
				}
			}
		}
	}

	private static void walk(ServerLevel level, Level state) {
		TrackNetwork network = NetworkData.get(level).network();
		for (var it = state.people.iterator(); it.hasNext();) {
			Person person = it.next();
			PassengerEntity entity = person.entity;
			if (entity.isRemoved() || !near(level, new Vec(entity.getX(), entity.getY(), entity.getZ()))) {
				entity.discard();
				it.remove();
				continue;
			}
			// the train it was making for has gone: back to waiting
			if (person.state == State.BOARDING && level.getGameTime() % 10 == 0 && TrainManager.trains(level).stream()
					.noneMatch(t -> t.formation().id().equals(person.train) && t.phase() == Train.Phase.DOORS_OPEN)) {
				person.state = State.WAITING;
				person.way.clear();
			}
			if (person.way.isEmpty()) {
				continue;
			}
			Vec target = person.way.get(0);
			double dx = target.x() - entity.getX();
			double dz = target.z() - entity.getZ();
			double left = Math.hypot(dx, dz);
			if (left <= person.speed + (person.state == State.BOARDING ? 0.9 : 0.05)) {
				person.way.remove(0);
				if (!person.way.isEmpty()) {
					continue;
				}
				if (person.state == State.TO_WAIT) {
					person.state = State.WAITING;
				} else if (person.state == State.BOARDING) {
					state.aboard.merge(person.train, 1, Integer::sum);
					entity.discard();
					it.remove();
				} else if (person.state == State.LEAVING) {
					entity.discard();
					it.remove();
				}
				continue;
			}
			double x = entity.getX() + dx / left * person.speed;
			double z = entity.getZ() + dz / left * person.speed;
			double y = Floor.at(level, x, entity.getY(), z);
			if (Double.isNaN(y)) {
				// no way on without a high step or a drop: stand still
				person.way.clear();
				continue;
			}
			float yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
			entity.setPos(x, y, z);
			entity.setYRot(yaw);
			entity.setYHeadRot(yaw);
			entity.setYBodyRot(yaw);
		}
	}
}

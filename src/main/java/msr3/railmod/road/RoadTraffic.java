package msr3.railmod.road;

import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** Runs the road traffic near players: spawns cars and buses, closes crossings for trains, shows the vehicles. */
public final class RoadTraffic {
	private static final int MAX_CARS = 60;
	private static final double NEAR = 160;

	private static final class Traffic {
		final RoadSim sim = new RoadSim(new Random());
		final Map<RoadSim.Car, RoadCarEntity> seen = new IdentityHashMap<>();
		final Map<UUID, Long> spawned = new HashMap<>();
		/** Crossings closed, and until which tick at least. */
		final Map<UUID, Long> closed = new HashMap<>();
		/** Departures already gone, and the car of each bus that is out. */
		final Set<UUID> left = new HashSet<>();
		final Map<UUID, RoadSim.Car> out = new HashMap<>();
		/** Buses brought out by hand, by their unit. */
		final Map<UUID, RoadSim.Car> parked = new HashMap<>();
		long revision = -1;
	}

	private static final Map<ServerLevel, Traffic> LEVELS = new WeakHashMap<>();

	private RoadTraffic() {
	}

	static void register() {
		ServerTickEvents.END_WORLD_TICK.register(RoadTraffic::tick);
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> send(handler.getPlayer()));
		ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, from, to) -> send(player));
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> LEVELS.clear());
	}

	public static void sync(ServerLevel level) {
		level.players().forEach(RoadTraffic::send);
	}

	private static void send(ServerPlayer player) {
		if (ServerPlayNetworking.canSend(player, RoadSyncPayload.TYPE)) {
			var data = RoadData.get(player.serverLevel());
			ServerPlayNetworking.send(player, new RoadSyncPayload(data.save(new CompoundTag(), player.registryAccess())));
			Traffic traffic = LEVELS.get(player.serverLevel());
			ServerPlayNetworking.send(player,
					new RoadStatePayload(traffic == null ? List.of() : List.copyOf(traffic.closed.keySet())));
		}
	}

	/** Stands a bus at its depot, to be driven by hand. Returns what is wrong, or null. */
	static String bringOut(ServerLevel level, RoadData data, UUID unit) {
		BusUnit bus = data.buses().get(unit);
		if (bus == null) {
			return "gone";
		}
		Traffic traffic = LEVELS.computeIfAbsent(level, l -> new Traffic());
		if (traffic.parked.containsKey(unit) || traffic.out.containsKey(unit)) {
			return "out";
		}
		var home = data.layout().marker(bus.depot());
		if (home == null) {
			return "no_depot";
		}
		Vec at = data.lines().curve(home.segment()).position(home.s());
		double length = bus.vehicle().isEmpty() ? RoadPacks.Size.BUS.length() : RoadPacks.size(bus.vehicle()).length();
		RoadSim.Car car = traffic.sim.park(data.lines(), at, bus.vehicle(), length);
		if (car == null) {
			return "out";
		}
		traffic.parked.put(unit, car);
		return null;
	}

	/** Takes a bus off the road, wherever it is. */
	static String takeIn(ServerLevel level, UUID unit) {
		Traffic traffic = LEVELS.get(level);
		if (traffic == null) {
			return "gone";
		}
		RoadSim.Car parked = traffic.parked.remove(unit);
		RoadSim.Car running = traffic.out.remove(unit);
		for (RoadSim.Car car : new RoadSim.Car[] {parked, running}) {
			if (car != null) {
				traffic.sim.remove(car);
			}
		}
		return parked == null && running == null ? "gone" : null;
	}

	/** The simulated vehicle an entity shows, or null. */
	static RoadSim.Car car(RoadCarEntity entity) {
		Traffic traffic = LEVELS.get((ServerLevel) entity.level());
		if (traffic != null) {
			for (var entry : traffic.seen.entrySet()) {
				if (entry.getValue() == entity) {
					return entry.getKey();
				}
			}
		}
		return null;
	}

	static boolean takeOver(RoadCarEntity entity) {
		RoadSim.Car car = car(entity);
		if (car == null) {
			return false;
		}
		LEVELS.get((ServerLevel) entity.level()).sim.takeOver(car);
		return true;
	}

	static void letGo(RoadCarEntity entity) {
		RoadSim.Car car = car(entity);
		if (car != null) {
			var level = (ServerLevel) entity.level();
			LEVELS.get(level).sim.letGo(RoadData.get(level).layout(), car);
		}
	}

	static void remove(RoadCarEntity entity) {
		RoadSim.Car car = car(entity);
		if (car != null) {
			LEVELS.get((ServerLevel) entity.level()).sim.remove(car);
		}
		entity.discard();
	}

	private static boolean near(ServerLevel level, Vec at) {
		return level.players().stream().anyMatch(p -> Math.hypot(p.getX() - at.x(), p.getZ() - at.z()) < NEAR);
	}

	private static void tick(ServerLevel level) {
		RoadData data = RoadData.get(level);
		if (data.lines().segments().isEmpty()) {
			return;
		}
		Traffic traffic = LEVELS.computeIfAbsent(level, l -> new Traffic());
		RoadLayout layout = data.layout();
		TrackNetwork roads = data.lines();
		if (traffic.revision != data.revision()) {
			traffic.revision = data.revision();
			traffic.sim.relaid(layout);
		}
		long now = level.getGameTime();
		crossings(level, data, traffic, now);
		spawn(level, data, layout, traffic, now);
		dispatch(data, layout, traffic);
		traffic.sim.step(layout, surroundings(level, data, traffic, now), 0.05);
		for (var car : List.copyOf(traffic.sim.cars())) {
			if (!car.bus && !near(level, RoadSim.position(roads, car))) {
				traffic.sim.remove(car);
			}
		}
		show(level, roads, traffic);
	}

	/** Closed while a train stands on or is coming to the crossing, and two seconds after. */
	private static void crossings(ServerLevel level, RoadData data, Traffic traffic, long now) {
		var trains = TrainManager.trains(level);
		boolean changed = false;
		for (RoadMarker marker : data.markers().values()) {
			if (marker.kind() == RoadMarker.Kind.CROSSING
					&& trains.stream().anyMatch(t -> t.passesWithin(marker.position(), Math.max(300, t.speed() * 25), marker.value() / 10.0 + 5))) {
				changed |= traffic.closed.put(marker.id(), now + 40) == null;
			}
		}
		// the lanes of one crossing work as one
		for (RoadMarker marker : data.markers().values()) {
			if (marker.kind() == RoadMarker.Kind.CROSSING && !traffic.closed.containsKey(marker.id())) {
				for (var entry : List.copyOf(traffic.closed.entrySet())) {
					RoadMarker other = data.markers().get(entry.getKey());
					if (other != null && other.position().distance(marker.position()) < 30) {
						traffic.closed.put(marker.id(), entry.getValue());
						changed = true;
						break;
					}
				}
			}
		}
		changed |= traffic.closed.entrySet().removeIf(e -> e.getValue() < now || !data.markers().containsKey(e.getKey()));
		if (changed) {
			var state = new RoadStatePayload(List.copyOf(traffic.closed.keySet()));
			level.players().stream().filter(p -> ServerPlayNetworking.canSend(p, RoadStatePayload.TYPE))
					.forEach(p -> ServerPlayNetworking.send(p, state));
		}
	}

	private static void spawn(ServerLevel level, RoadData data, RoadLayout layout, Traffic traffic, long now) {
		Random random = new Random(now);
		for (RoadMarker marker : data.markers().values()) {
			if (marker.kind() == RoadMarker.Kind.SPAWN && traffic.sim.cars().stream().filter(c -> !c.bus).count() < MAX_CARS
					&& now - traffic.spawned.getOrDefault(marker.id(), -100000L) >= marker.value() * 20L
					&& near(level, marker.position())) {
				String vehicle = RoadPacks.pick(random, false);
				if (traffic.sim.spawn(layout.roads(), marker.position(), vehicle, false,
						RoadPacks.size(vehicle).length()) != null) {
					traffic.spawned.put(marker.id(), now);
				}
			}
		}
	}

	/** Sends out the buses whose time has come; one not yet back goes when it is, up to ten minutes late. */
	private static void dispatch(RoadData data, RoadLayout layout, Traffic traffic) {
		double now = TrainManager.clock().at(java.time.Instant.now()).seconds() % 86400;
		traffic.left.removeIf(id -> !data.departures().containsKey(id)
				|| !BusTimes.due(data.departures().get(id).time(), now));
		traffic.out.values().removeIf(car -> !traffic.sim.cars().contains(car));
		traffic.parked.values().removeIf(car -> !traffic.sim.cars().contains(car));
		for (BusDeparture departure : data.departures().values()) {
			if (!BusTimes.due(departure.time(), now) || traffic.left.contains(departure.id())
					|| traffic.out.containsKey(departure.bus()) || traffic.parked.containsKey(departure.bus())) {
				continue;
			}
			BusUnit bus = data.buses().get(departure.bus());
			BusRoute route = data.routes().get(departure.route());
			if (bus == null || route == null) {
				continue;
			}
			// a unit whose pack or model is no longer a bus runs as some other bus
			String model = RoadPacks.vehicles().containsKey(bus.vehicle()) && RoadPacks.vehicles().get(bus.vehicle()).bus()
					? bus.vehicle() : RoadPacks.pick(new Random(bus.id().getLeastSignificantBits()), true);
			double length = model.isEmpty() ? RoadPacks.Size.BUS.length() : RoadPacks.size(model).length();
			RoadSim.Car car = traffic.sim.spawnBus(layout, bus.depot(), route, model, length);
			if (car != null) {
				traffic.left.add(departure.id());
				traffic.out.put(bus.id(), car);
			}
		}
	}

	private static RoadSim.Surroundings surroundings(ServerLevel level, RoadData data, Traffic traffic, long now) {
		List<RoadSim.Obstacle> obstacles = new ArrayList<>();
		// nobody is run over: people and animals near any vehicle are in its way
		TrackNetwork roads = data.lines();
		List<Vec> vehicles = traffic.sim.cars().stream().map(c -> RoadSim.position(roads, c)).toList();
		for (var entity : level.getAllEntities()) {
			if (entity instanceof LivingEntity living && !living.isSpectator() && !living.isPassenger()
					&& vehicles.stream().anyMatch(v -> Math.hypot(v.x() - living.getX(), v.z() - living.getZ()) < 60)) {
				obstacles.add(new RoadSim.Obstacle(new Vec(living.getX(), living.getY(), living.getZ()), living.getBbWidth() / 2));
			}
		}
		Set<UUID> busy = new HashSet<>();
		for (RoadMarker marker : data.markers().values()) {
			Vec at = marker.position();
			if (marker.kind() == RoadMarker.Kind.CROSSWALK && near(level, at) && !level.getEntitiesOfClass(
					ServerPlayer.class, new AABB(at.x() - 3.5, at.y() - 1, at.z() - 3.5, at.x() + 3.5, at.y() + 2.5,
							at.z() + 3.5), p -> !p.isSpectator() && !p.isPassenger()).isEmpty()) {
				busy.add(marker.id());
			}
		}
		return new RoadSim.Surroundings(marker -> switch (marker.kind()) {
			case SIGNAL -> Signals.colour(marker.value(), now) != Signals.Colour.GREEN;
			case CROSSWALK -> busy.contains(marker.id());
			case CROSSING -> traffic.closed.containsKey(marker.id());
			default -> false;
		}, obstacles, stop -> level.players().stream().anyMatch(p -> !p.isSpectator() && !p.isPassenger()
				&& Math.hypot(p.getX() - stop.position().x(), p.getZ() - stop.position().z()) < 6
				&& Math.abs(p.getY() - stop.position().y()) < 3));
	}

	private static void show(ServerLevel level, TrackNetwork roads, Traffic traffic) {
		var alive = new java.util.IdentityHashMap<RoadSim.Car, Boolean>();
		traffic.sim.cars().forEach(c -> alive.put(c, true));
		var gone = traffic.seen.entrySet().iterator();
		while (gone.hasNext()) {
			var entry = gone.next();
			if (!alive.containsKey(entry.getKey())) {
				entry.getValue().discard();
				gone.remove();
			}
		}
		for (RoadSim.Car car : traffic.sim.cars()) {
			Vec at = RoadSim.position(roads, car);
			Vec heading = RoadSim.heading(roads, car);
			float yaw = (float) (Mth.atan2(-heading.x(), heading.z()) * Mth.RAD_TO_DEG);
			float pitch = (float) (-Math.asin(heading.y()) * Mth.RAD_TO_DEG);
			RoadCarEntity entity = traffic.seen.get(car);
			if (entity != null && !entity.isRemoved()) {
				entity.setPos(at.x(), at.y(), at.z());
				entity.setYRot(yaw);
				entity.setXRot(pitch);
				entity.setSignals(car.doors, car.braking);
				car.requested = entity.requested();
			} else if (level.isPositionEntityTicking(BlockPos.containing(at.x(), at.y(), at.z()))) {
				entity = new RoadCarEntity(Roads.CAR, level);
				entity.setVehicle(car.vehicle, car.bus);
				entity.moveTo(at.x(), at.y(), at.z(), yaw, pitch);
				level.addFreshEntity(entity);
				traffic.seen.put(car, entity);
			}
		}
	}
}

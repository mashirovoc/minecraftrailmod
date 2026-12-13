package msr3.railmod.sim;

import msr3.railmod.RailMod;
import msr3.railmod.net.DriveInputPayload;
import msr3.railmod.net.DriveStatePayload;
import msr3.railmod.net.HornPayload;
import msr3.railmod.net.SignalPayload;
import msr3.railmod.schedule.ServiceTime;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.CarEntity;
import msr3.railmod.vehicle.Formation;
import msr3.railmod.vehicle.RailEntities;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Runs the trains on the server. Trains are pure data; car entities exist only while a
 * player is near (SPEC §3.4). Trains out of the depot are not saved yet (Phase 4).
 *
 * <p>A registered formation that is not in service stands visibly in its depot. A depot
 * has one stopping place, so it shows one formation, and none while one of its trains
 * is out: the track is then free for leaving and returning.
 */
public final class TrainManager {
	private static final class Running {
		final Train train;
		final CarEntity[] cars;
		double lastSpeed;
		int shownNotch;
		UUID driver;
		boolean deadlockLogged;
		double heldAtStop;
		/** Set while on the way to couple onto another train. */
		Join join;
		/** Seconds stood waiting for the half to couple with. */
		double waitedToJoin;
		/** The set carried to be left at a stop, the one now going to its yard, and the last stop looked at. */
		UUID set;
		UUID away;
		int looked = -1;
		/** For cars left at the back of a train: that train, which they wait for to draw out. */
		UUID follows;
		/** The departure a set had planned from its siding, before the late train it joins was added to it. */
		double plannedLeave = Double.NaN;
		/** The other formations in this train. */
		final Set<UUID> carries = new HashSet<>();
		/** For a waiting train: the depot marker as it was when the train was put there. */
		Marker placedAt;

		Running(Train train) {
			this.train = train;
			this.cars = new CarEntity[train.formation().cars()];
		}

		void discardCars() {
			for (CarEntity car : cars) {
				if (car != null) {
					car.discard();
				}
			}
		}
	}

	/** Where a train couples onto the one of formation 'onto'; call is that stop's place among its calls. */
	record Join(UUID onto, String station, String platform, int call) {
	}

	private static final Map<ResourceKey<Level>, Map<UUID, Running>> TRAINS = new HashMap<>();
	private static final Map<ResourceKey<Level>, SignalSystem> SIGNALS = new HashMap<>();
	/** What each signal shows, kept up to date whether or not anyone is looking. */
	private static final Map<ResourceKey<Level>, Map<UUID, Integer>> ASPECTS = new HashMap<>();

	private static SignalSystem system(ServerLevel level) {
		return SIGNALS.computeIfAbsent(level.dimension(),
				k -> new SignalSystem(id -> msr3.railmod.signal.SignalCaps.cap(level, id)));
	}

	/** The aspect a signal marker shows now, 0 stop to 5 high speed clear; HIGH for one that is not known. */
	public static int aspect(ServerLevel level, UUID signal) {
		return ASPECTS.getOrDefault(level.dimension(), Map.of()).getOrDefault(signal, SignalSystem.HIGH);
	}

	/** Every train of the level, including those only standing in their depot. */
	public static List<Train> every(ServerLevel level) {
		return of(level).values().stream().map(r -> r.train).toList();
	}
	private static long lastTick;
	private static double elapsed;
	private static double debt;

	private TrainManager() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			long time = System.nanoTime();
			elapsed = step(lastTick == 0 ? Motion.STEP : Math.min(5, (time - lastTick) / 1e9));
			lastTick = time;
			server.getAllLevels().forEach(TrainManager::tick);
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			TRAINS.clear();
			SIGNALS.clear();
			lastTick = 0;
			debt = 0;
		});
	}

	/**
	 * Time to simulate this tick. Ticks are uneven, and moving by the measured time made
	 * trains visibly jerk; instead every tick is nearly the same and the difference to the
	 * real clock is paid off a little at a time. Only a real stall is jumped over.
	 */
	private static double step(double real) {
		debt += real - Motion.STEP;
		double extra = Math.abs(debt) > 1 ? debt : Math.max(-0.003, Math.min(0.003, debt * 0.05));
		debt -= extra;
		return Motion.STEP + extra;
	}

	private static Map<UUID, Running> of(ServerLevel level) {
		return TRAINS.computeIfAbsent(level.dimension(), key -> new LinkedHashMap<>());
	}

	/** Whether the track the train starts on is free of other trains. */
	static boolean canPlace(ServerLevel level, Train train) {
		// its own waiting self and others waiting in the same depot give way
		return !SignalSystem.overlaps(NetworkData.get(level).network(), train.occupant(), of(level).values().stream()
				.filter(r -> !r.train.formation().id().equals(train.formation().id()) && !waitingAt(r, train.formation().depot()))
				.map(r -> r.train.occupant()).toList());
	}

	private static boolean waitingAt(Running running, UUID depot) {
		return running.train.phase() == Train.Phase.WAITING && running.train.formation().depot().equals(depot);
	}

	/** A train that is to couple onto another on the way. */
	static void add(ServerLevel level, Train train, Join join) {
		add(level, train);
		Running running = of(level).get(train.formation().id());
		running.join = join;
		if (join != null) {
			// it may go up to the train it is to join past signals that train holds
			train.coupleWith(join.onto());
		}
	}

	/** Notes that a train has a set with it, to be left on the way; the set is then not in its yard. */
	static void carry(ServerLevel level, UUID train, UUID set) {
		Running running = of(level).get(train);
		Running waiting = of(level).remove(set);
		if (waiting != null) {
			waiting.discardCars();
		}
		running.set = set;
		running.carries.add(set);
	}

	/** Leaves sets of cars where the timetable pairs the train with a set that goes its own way from there. */
	private static void changeSets(ServerLevel level, TrackNetwork network) {
		var formations = NetworkData.get(level).formations();
		for (Running running : List.copyOf(of(level).values())) {
			Train train = running.train;
			// cars left at the back wait, doors open, till the whole of the train they were part of is past the next signal
			// (from then on the signals keep them apart)
			if (running.follows != null) {
				Train front = train(level, running.follows);
				if (front == null || Coupling.clear(network, front, train)) {
					running.follows = null;
					train.await(false);
				}
				continue;
			}
			// the front of the train waits until the set that left is out of its way
			if (running.away != null) {
				if (train(level, running.away) == null) {
					running.away = null;
					train.await(false);
				}
				continue;
			}
			// at a two-way marker, where the middle stops, a train short of the cars it is to pick up stops forward, so
			// that the whole is where it belongs (a one-way marker is where the front stops: nothing to move there)
			if (train.phase() == Train.Phase.RUNNING && running.set == null && !train.adjusted()
					&& train.reached() < train.calls().size()) {
				var ahead = train.calls().get(train.reached()).change();
				Formation extra = ahead == null || ahead.drop() ? null : formations.get(ahead.set());
				if (extra != null && network.marker(train.currentStop()) instanceof StationMarker mark
						&& mark.direction() == MarkerDirection.BOTH) {
					train.stopBeyond(network, extra.length() / 2);
				}
			}
			if (train.phase() != Train.Phase.DOORS_OPEN || train.reached() == running.looked || train.reached() < 1) {
				continue;
			}
			running.looked = train.reached();
			var change = train.calls().get(train.reached() - 1).change();
			Formation set = change == null ? null : formations.get(change.set());
			if (set == null || !(network.marker(train.currentStop()) instanceof StationMarker station)) {
				continue;
			}
			if (change.drop() && change.rear() && set.id().equals(running.set)) {
				Train[] parts = Coupling.dropRear(network, train, set, change.away(), settings());
				if (parts == null) {
					RailMod.LOGGER.warn("{} cannot leave {} here", train.formation().name(), set.name());
					continue;
				}
				List<CarEntity> all = Coupling.frontFirst(train, java.util.Arrays.asList(running.cars));
				int front = all.size() - set.cars();
				of(level).remove(train.formation().id());
				Running rear = take(level, parts[0], all.subList(front, all.size()));
				rear.looked = 1;
				rear.follows = train.formation().id();
				parts[0].await(true);
				Running rest = take(level, parts[1], all.subList(0, front));
				rest.looked = 1;
				rest.carries.addAll(running.carries);
				rest.carries.remove(set.id());
			} else if (change.drop() && set.id().equals(running.set)) {
				Train[] halves = Coupling.drop(network, train, set, change.away(), settings());
				if (halves == null) {
					RailMod.LOGGER.warn("{} cannot leave {} here", train.formation().name(), set.name());
					continue;
				}
				List<CarEntity> cars = Coupling.frontFirst(train, java.util.Arrays.asList(running.cars));
				// out of the list first: or the second half, taking its place, would discard the cars just given to the
				// first, and put whoever rides in them off the train
				of(level).remove(train.formation().id());
				Running away = take(level, halves[0], cars.subList(0, set.cars()));
				away.looked = 0;
				Running rest = take(level, halves[1], cars.subList(set.cars(), cars.size()));
				rest.away = set.id();
				rest.looked = 1;
				rest.carries.addAll(running.carries);
				rest.carries.remove(set.id());
				halves[1].await(true);
			}
		}
	}

	private static boolean carried(ServerLevel level, UUID formation) {
		return of(level).values().stream().anyMatch(r -> r.carries.contains(formation));
	}

	/** Seconds a set stands at the platform, its doors opening, before it counts as coupled. */
	private static final double DOORS_FIRST = 6;

	private static boolean standsAt(TrackNetwork network, Train train, String station, String platform) {
		return (train.phase() == Train.Phase.DOORS_OPEN || train.phase() == Train.Phase.DOORS_CLOSING)
				&& network.marker(train.currentStop()) instanceof StationMarker s && s.station().equals(station)
				&& s.platform().equals(platform);
	}

	/** A train of a new shape takes over the car entities that are already there, riders and all. */
	private static Running take(ServerLevel level, Train train, List<CarEntity> cars) {
		Running next = new Running(train);
		for (int i = 0; i < next.cars.length && i < cars.size(); i++) {
			next.cars[i] = cars.get(i);
		}
		Running replaced = of(level).put(train.formation().id(), next);
		if (replaced != null) {
			for (CarEntity car : replaced.cars) {
				if (car != null && !cars.contains(car)) {
					car.discard();
				}
			}
		}
		return next;
	}

	/** The first call at or after 'from' that is at the platform; -1 if none. */
	private static int nextCall(TrackNetwork network, List<Train.Call> calls, String station, String platform, int from) {
		for (int i = from; i < calls.size(); i++) {
			if (network.marker(calls.get(i).target()) instanceof StationMarker s && s.station().equals(station)
					&& s.platform().equals(platform)) {
				return i;
			}
		}
		return -1;
	}

	/** Divides and couples the trains that have got to where they do. */
	private static void couple(ServerLevel level, TrackNetwork network) {
		for (Running running : List.copyOf(of(level).values())) {
			Train train = running.train;
			Join join = running.join;
			if (join == null || !of(level).containsKey(train.formation().id())) {
				continue;
			}
			Running onto = of(level).get(join.onto());
			boolean out = onto != null && onto.train.phase() != Train.Phase.WAITING;
			// the train's next visit to the station (its calls run through many trips, and it has been there before)
			int meets = out ? nextCall(network, onto.train.calls(), join.station(), join.platform(), Math.max(0, onto.train.reached() - 1)) : -1;
			boolean gone = out && !standsAt(network, onto.train, join.station(), join.platform()) && meets < 0;
			if (train.phase() == Train.Phase.HALTED) {
				// stuck somewhere it cannot get back from: off the track, to try again with the next trip
				recall(level, train.formation().id());
				continue;
			}
			running.waitedToJoin = train.speed() == 0 && !(out && standsAt(network, onto.train, join.station(), join.platform()))
					&& train.phase() != Train.Phase.DOORS_CLOSING ? running.waitedToJoin + elapsed : 0;
			if (gone || running.waitedToJoin > 600) {
				// the train it was to join is not coming. Still in its siding, it stays there (and is tried again with the next
				// trip); a set that has left it cannot be sent back, so it carries on
				if (train.reached() == join.call() && train.phase() == Train.Phase.DOORS_OPEN
						&& !standsAt(network, train, join.station(), join.platform())) {
					RailMod.LOGGER.info("{} stays in its siding: {} is not coming", train.formation().name(), join.station());
					recall(level, train.formation().id());
					continue;
				}
				running.join = null;
				train.stopAsPlanned();
				train.await(false);
				continue;
			}
			boolean there = out && standsAt(network, onto.train, join.station(), join.platform());
			boolean arrived = train.reached() == join.call() + 1 && standsAt(network, train, join.station(), join.platform());
			// a set stays in its siding until the train it joins is standing at the station: when that train is late, the
			// set leaves late by as much (and when it is early, the set is not left behind)
			// in a siding it stays until the train stands at the station. Elsewhere (on a branch) it goes by its own time,
			// put back by as much as the train is late, once the train is on its way in: it waits short of the junction
			boolean siding = network.marker(train.currentStop()) instanceof StationMarker at && at.stabling();
			boolean coming = out && onto.train.phase() == Train.Phase.RUNNING
					&& network.marker(onto.train.currentStop()) instanceof StationMarker next && next.station().equals(join.station())
					&& next.platform().equals(join.platform());
			if (train.reached() == join.call() && train.phase() == Train.Phase.DOORS_OPEN
					&& !standsAt(network, train, join.station(), join.platform())) {
				// the train it joins is late by so much: the set leaves its siding as much later than it planned
				if (running.plannedLeave != running.plannedLeave) {
					running.plannedLeave = train.plannedHere();
				}
				// (how late it was on leaving its last stop: its delay as it stands grows while it waits for this set,
				// which must not push the set back in turn)
				if (out && onto.train.leftLate() > 0 && !Double.isNaN(running.plannedLeave)) {
					train.holdDepartureUntil(running.plannedLeave + onto.train.leftLate());
				}
				if (!there && (siding || !coming)) {
					// (just beyond the lead a departure is begun with, so that it goes almost as soon as the train stands)
					train.holdForTrain(now() + 9);
				} else if (there) {
					// the train it joins is standing here: it waits for this set, which is now on its way
					onto.train.await(true);
				}
				continue;
			}
			if (arrived) {
				train.await(true);
				if (there && train.openFor() >= DOORS_FIRST) {
					Train whole = Coupling.merge(network, onto.train, train, settings());
					if (whole != null) {
						List<CarEntity> cars = new ArrayList<>(Coupling.frontFirst(onto.train, java.util.Arrays.asList(onto.cars)));
						cars.addAll(Coupling.frontFirst(train, java.util.Arrays.asList(running.cars)));
						of(level).remove(train.formation().id());
						Running next = take(level, whole, cars);
						// what is picked up is the one to be left again further on
						next.set = train.formation().id();
						next.looked = whole.reached();
						next.carries.addAll(onto.carries);
						next.carries.add(train.formation().id());
					}
				}
				continue;
			}
			if (there) {
				onto.train.await(true);
			}
			if (train.phase() == Train.Phase.RUNNING && train.reached() == join.call()) {
				if (!there || !Coupling.closeUp(train, onto.train)) {
					// wait well short of the platform until the front half is standing there
					double waits = train.formation().length() + (onto == null ? 160 : onto.train.formation().length()) + 40;
					// coming off a branch it stays clear of the line till the train has gone by
					double branch = out ? train.shortOfBranch(onto.train.route()) : Double.NaN;
					train.stopShort(Double.isNaN(branch) ? waits : Math.max(waits, branch), false);
				}
			}
		}
	}

	static void add(ServerLevel level, Train train) {
		UUID id = train.formation().id();
		of(level).values().removeIf(r -> {
			boolean giveWay = !r.train.formation().id().equals(id) && waitingAt(r, train.formation().depot());
			if (giveWay) {
				r.discardCars();
			}
			return giveWay;
		});
		Running next = new Running(train);
		Running old = of(level).get(id);
		if (old != null) {
			// the same cars carry on, so that whoever sits in them stays aboard
			System.arraycopy(old.cars, 0, next.cars, 0, Math.min(old.cars.length, next.cars.length));
			for (int i = next.cars.length; i < old.cars.length; i++) {
				if (old.cars[i] != null) {
					old.cars[i].discard();
				}
			}
		}
		of(level).put(id, next);
	}

	/** Whether the depot is shared: several formations belong to it, and would stand on one another. */
	private static boolean shared(NetworkData data, UUID depot) {
		return data.formations().values().stream().filter(f -> f.depot().equals(depot)).count() > 1;
	}

	/**
	 * Puts formations that are not in service into their depots, and takes away outdated ones. A depot of several
	 * formations shows each only while it leaves (and not when it comes back); a depot of one always shows it.
	 */
	static void showWaiting(ServerLevel level) {
		NetworkData data = NetworkData.get(level);
		TrackNetwork network = data.network();
		of(level).values().removeIf(r -> {
			boolean outdated = r.train.phase() == Train.Phase.WAITING
					&& (!data.formations().containsKey(r.train.formation().id())
					|| shared(data, r.train.formation().depot())
					|| !r.placedAt.equals(network.marker(r.train.formation().depot()))
					|| r.train.route().segments().stream().anyMatch(id -> network.segment(id) == null));
			if (outdated) {
				r.discardCars();
			}
			return outdated;
		});
		for (Formation formation : data.formations().values()) {
			if (shared(data, formation.depot()) || of(level).containsKey(formation.id()) || carried(level, formation.id()) || of(level).values().stream()
					.anyMatch(r -> r.train.formation().depot().equals(formation.depot()))) {
				continue;
			}
			Train train = Train.waiting(network, formation, settings());
			if (train != null && canPlace(level, train)) {
				add(level, train);
				of(level).get(formation.id()).placedAt = network.marker(formation.depot());
			}
		}
	}

	public static Train train(ServerLevel level, UUID formation) {
		Running running = of(level).get(formation);
		return running == null || running.train.phase() == Train.Phase.WAITING ? null : running.train;
	}

	/** Whether the formation is in service (not merely standing in its depot). */
	public static boolean isOut(ServerLevel level, UUID formation) {
		return train(level, formation) != null || carried(level, formation);
	}

	/** Removes the train from the track and puts it back in its depot. */
	public static void recall(ServerLevel level, UUID formation) {
		Running running = of(level).remove(formation);
		if (running != null) {
			running.discardCars();
		}
	}

	/** The cars of a train that are in the world now. */
	public static List<CarEntity> cars(ServerLevel level, java.util.UUID formation) {
		Running running = of(level).get(formation);
		return running == null ? List.of()
				: java.util.Arrays.stream(running.cars).filter(c -> c != null && !c.isRemoved()).toList();
	}

	public static List<Train> trains(ServerLevel level) {
		return of(level).values().stream().map(r -> r.train).filter(t -> t.phase() != Train.Phase.WAITING).toList();
	}

	private static void tick(ServerLevel level) {
		Collection<Running> all = of(level).values();
		TrackNetwork track = NetworkData.get(level).network();
		if (level.getServer().getTickCount() % 10 == 0) {
			showSignals(level, track);
			showWaiting(level);
		}
		if (all.isEmpty()) {
			return;
		}
		TrackNetwork network = NetworkData.get(level).network();
		// move by real elapsed time so that a slow server still keeps the timetable
		double now = now();
		List<UUID> finished = new ArrayList<>();
		var authorities = system(level)
				.update(network, all.stream().map(r -> r.train.occupant()).toList());
		double[] aspectSpeeds = java.util.Arrays.stream(RailMod.config().signal.speedsKmh)
				.mapToDouble(v -> v / 3.6).toArray();
		for (Running running : all) {
			Train train = running.train;
			if (train.phase() != Train.Phase.HALTED && train.phase() != Train.Phase.WAITING
					&& train.route().segments().stream().anyMatch(id -> network.segment(id) == null)) {
				train.halt();
			}
			train.signal(authorities.get(train.formation().id()), aspectSpeeds);
			watchDeadlock(running);
			updateDriver(level, running);
			Train.Phase before = train.phase();
			for (double left = elapsed; left > 1e-9; left -= Motion.STEP + 0.005) {
				train.tick(network, Math.min(Motion.STEP + 0.005, left), now);
			}
			if (before != Train.Phase.HALTED && train.phase() == Train.Phase.HALTED) {
				notifyHalt(level, train);
			}
			if (train.phase() == Train.Phase.DONE) {
				finished.add(train.formation().id());
			} else {
				updateCars(level, network, running);
				if (running.driver != null && level.getServer().getTickCount() % 2 == 0) {
					sendHud(level, network, running);
				}
				if (level.getServer().getTickCount() % 20 == 0) {
					showInfo(level, network, running);
				}
			}
		}
		couple(level, network);
		changeSets(level, network);
		if (level.getServer().getTickCount() % 20 == 0) {
			tellRiders(level);
		}
		// back in the depot: the cars stay and wait there
		for (UUID id : finished) {
			// a coupled set goes in as its own cars only
			Running ending = of(level).get(id);
			if (ending != null && !ending.carries.isEmpty()) {
				recall(level, id);
				continue;
			}
			Formation formation = NetworkData.get(level).formations().get(id);
			Train train = formation == null || shared(NetworkData.get(level), formation.depot()) ? null
					: Train.waiting(network, formation, settings());
			if (train != null && canPlace(level, train)) {
				add(level, train);
				of(level).get(id).placedAt = network.marker(formation.depot());
			} else {
				recall(level, id);
			}
		}
	}

	/** Tells each player who rides a train what train it is. */
	private static void tellRiders(ServerLevel level) {
		for (ServerPlayer player : level.players()) {
			if (!(player.getVehicle() instanceof CarEntity car)) {
				continue;
			}
			for (var entry : of(level).entrySet()) {
				Running running = entry.getValue();
				if (java.util.Arrays.asList(running.cars).contains(car)) {
					var info = RideInfo.of(NetworkData.get(level), running.train, entry.getKey(), running.carries);
					if (info != null) {
						ServerPlayNetworking.send(player, info);
					}
					break;
				}
			}
		}
	}

	private static void notifyHalt(ServerLevel level, Train train) {
		RailMod.LOGGER.warn("Train {} halted: its route is broken", train.formation().name());
		for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
			if (player.hasPermissions(2)) {
				player.sendSystemMessage(Component.translatable("msr3railmod.train.halted", train.formation().name()));
			}
		}
	}

	private static void updateCars(ServerLevel level, TrackNetwork network, Running running) {
		double range = (level.getServer().getPlayerList().getViewDistance()
				+ RailMod.config().sim.materializeMarginChunks) * 16.0;
		Train train = running.train;
		boolean left = train.doorsOpen(network, true);
		boolean right = train.doorsOpen(network, false);
		Formation registered = NetworkData.get(level).formations().get(train.formation().id());
		var set = train.state();
		int sign = set.sign() >= 0 ? set.sign() : registered == null ? train.formation().sign() : registered.sign();
		// automatic operation has no handle: show what it is doing
		double change = train.speed() - running.lastSpeed;
		running.lastSpeed = train.speed();
		running.shownNotch = train.manual() ? train.notch()
				: change > 0.005 ? 4 : change < -0.005 ? -4 : train.speed() == 0 ? -4 : 0;
		for (int i = 0; i < running.cars.length; i++) {
			Vec[] pose = train.carPose(i);
			Vec p = pose[0];
			Vec heading = pose[1];
			float yaw = (float) (Mth.atan2(-heading.x(), heading.z()) * Mth.RAD_TO_DEG);
			float pitch = (float) (-Math.asin(heading.y()) * Mth.RAD_TO_DEG);

			CarEntity car = running.cars[i];
			if (car != null && car.isRemoved()) {
				car = null;
			}
			boolean near = level.players().stream().anyMatch(
					player -> Math.hypot(player.getX() - p.x(), player.getZ() - p.z()) <= range);
			boolean ticking = level.isPositionEntityTicking(BlockPos.containing(p.x(), p.y(), p.z()));
			if (car == null) {
				if (near && ticking) {
					car = new CarEntity(RailEntities.CAR, level);
					car.setCarLength((float) train.formation().units().get(i).spec().carLength());
					car.setModel(train.formation().units().get(i).model(), train.formation().units().get(i).reversed());
					car.moveTo(p.x(), p.y(), p.z(), yaw, pitch);
					// doors already as they are, or the client would hear them move on appearing
					car.setDoors(left, right);
					// or the client would first see it facing north and turn it
					car.setHeading(yaw, pitch);
					car.setYRot(yaw);
					car.setXRot(pitch);
					level.addFreshEntity(car);
				}
			} else if ((!near || !ticking) && car.getPassengers().isEmpty()) {
				car.discard();
				car = null;
			}
			if (car != null) {
				// the cars change places and ends when a train divides or couples
				car.setCarLength((float) train.formation().units().get(i).spec().carLength());
				car.setModel(train.formation().units().get(i).model(), train.formation().units().get(i).reversed());
				car.setPos(p.x(), p.y(), p.z());
				car.setHeading(yaw, pitch);
				car.setYRot(yaw);
				car.setXRot(pitch);
				car.setDoors(left, right);
				car.setEquipment(set.lightsOn(), set.pantographUp());
				car.setTrain(train.formation().id().hashCode());
				car.setReleasing(train.releasingBrakes());
				car.setFront(i == 0 ? 1 : i == running.cars.length - 1 ? -1 : 0, sign);
				car.setMotion((float) (train.speed() * 3.6), running.shownNotch,
						// the car showing head lamps: the front one, or the other end while turning back
						i == (train.frontIsFirstCar() != train.lampsTurned() ? 0 : running.cars.length - 1));
			}
			running.cars[i] = car;
		}
	}

	public static ServiceTime clock() {
		return new ServiceTime(RailMod.config().zone(), RailMod.config().serviceDayStart);
	}

	/** Current time in epoch seconds, the time base of the trains. */
	public static double now() {
		return System.currentTimeMillis() / 1000.0;
	}

	static Train.Settings settings() {
		var config = RailMod.config();
		return new Train.Settings(config.schedule.defaultDwellSec, config.schedule.minDwellSec,
				config.sim.lateralAccel, config.signal.holdDoorsMeters);
	}

	/** Tells riders the next stop and the delay, on the action bar. */
	private static void showInfo(ServerLevel level, TrackNetwork network, Running running) {
		Train train = running.train;
		if (!(network.marker(train.currentStop()) instanceof StationMarker station)) {
			return;
		}
		boolean stopped = train.phase() == Train.Phase.DOORS_OPEN || train.phase() == Train.Phase.DOORS_CLOSING;
		Component name = Component.literal(station.station() + " " + station.platform());
		Component delay = train.delay() < 5 ? Component.translatable("msr3railmod.train.on_time")
				: Component.translatable("msr3railmod.train.late", Math.round(train.delay()));
		Component message = Component.translatable(
				stopped ? "msr3railmod.train.at" : "msr3railmod.train.next", name, delay);
		for (CarEntity car : running.cars) {
			if (car == null) {
				continue;
			}
			for (var passenger : car.getPassengers()) {
				if (passenger instanceof ServerPlayer player && !player.getUUID().equals(running.driver)) {
					player.displayClientMessage(message, true);
				}
			}
		}
	}

	private static Running ridden(ServerPlayer player) {
		for (Running running : of(player.serverLevel()).values()) {
			for (CarEntity car : running.cars) {
				if (car != null && player.getVehicle() == car) {
					return running;
				}
			}
		}
		return null;
	}

	/** The car at the front in the direction of travel, or null if it is not in the world. */
	private static CarEntity leadingCar(Running running) {
		return running.cars[running.train.frontIsFirstCar() ? 0 : running.cars.length - 1];
	}

	/** A driving key from a rider. Driving starts from the leading car (SPEC §11.2). */
	public static void input(ServerPlayer player, DriveInputPayload.Action action) {
		Running running = ridden(player);
		if (running == null) {
			if (action == DriveInputPayload.Action.TOGGLE) {
				player.displayClientMessage(Component.translatable("msr3railmod.drive.front_only"), true);
			}
			return;
		}
		Train train = running.train;
		boolean driving = player.getUUID().equals(running.driver);
		if (action == DriveInputPayload.Action.TOGGLE) {
			if (driving) {
				stopDriving(player.serverLevel(), running);
			} else if (!hasKey(player)) {
				player.displayClientMessage(Component.translatable("msr3railmod.drive.no_key"), true);
			} else if (train.phase() == Train.Phase.WAITING) {
				player.displayClientMessage(Component.translatable("msr3railmod.drive.waiting"), true);
			} else if (running.driver != null) {
				player.displayClientMessage(Component.translatable("msr3railmod.drive.taken"), true);
			} else if (player.getVehicle() != leadingCar(running)) {
				player.displayClientMessage(Component.translatable("msr3railmod.drive.front_only"), true);
			} else {
				running.driver = player.getUUID();
				train.setManual(true, RailMod.config().signal.atsWarnSec);
			}
			return;
		}
		if (!driving) {
			return;
		}
		// the driver faces the direction of travel; doors are numbered by the car's heading
		boolean turned = !train.frontIsFirstCar();
		switch (action) {
			case POWER -> train.setNotch(Math.max(train.notch(), -Protection.MAX_BRAKE - 1) + 1);
			case BRAKE -> train.setNotch(Math.max(train.notch() - 1, -Protection.MAX_BRAKE));
			case EMERGENCY -> train.setNotch(Protection.EMERGENCY);
			case DOOR_LEFT -> train.toggleDoor(!turned);
			case DOOR_RIGHT -> train.toggleDoor(turned);
			case HORN -> {
				if (player.getVehicle() instanceof CarEntity car) {
					var horn = new HornPayload(car.getId());
					player.serverLevel().players().forEach(p -> ServerPlayNetworking.send(p, horn));
				}
			}
			case TOGGLE -> {
			}
		}
	}

	/** Driving by hand takes the master controller key. */
	private static boolean hasKey(ServerPlayer player) {
		return player.getInventory().contains(stack -> stack.is(msr3.railmod.item.RailItems.MASTER_KEY));
	}

	private static void stopDriving(ServerLevel level, Running running) {
		ServerPlayer player = level.getServer().getPlayerList().getPlayer(running.driver);
		running.driver = null;
		running.train.setManual(false, 0);
		for (CarEntity car : running.cars) {
			if (car != null) {
				car.setDriver(-1, 1);
			}
		}
		if (player != null) {
			ServerPlayNetworking.send(player, DriveStatePayload.OFF);
		}
	}

	/** Returns to automatic operation when the driver leaves; changes cab after a reversal. */
	private static void updateDriver(ServerLevel level, Running running) {
		if (running.driver == null) {
			return;
		}
		ServerPlayer player = level.getServer().getPlayerList().getPlayer(running.driver);
		if (player == null || ridden(player) != running || !hasKey(player)) {
			stopDriving(level, running);
			return;
		}
		CarEntity lead = leadingCar(running);
		if (lead != null && player.getVehicle() != lead) {
			player.startRiding(lead, true);
		}
		for (CarEntity car : running.cars) {
			if (car != null) {
				car.setDriver(car == lead ? player.getId() : -1, running.train.frontIsFirstCar() ? 1 : -1);
			}
		}
	}

	private static void sendHud(ServerLevel level, TrackNetwork network, Running running) {
		ServerPlayer player = level.getServer().getPlayerList().getPlayer(running.driver);
		if (player == null) {
			return;
		}
		Train train = running.train;
		String name = network.marker(train.currentStop()) instanceof StationMarker s
				? s.station() + " " + s.platform() : "";
		double planned = train.plannedDeparture();
		int departure = Double.isNaN(planned) ? -1
				: (int) Math.round(clock().at(Instant.ofEpochMilli((long) (planned * 1000))).seconds());
		var authority = train.authority();
		boolean signal = authority.signal() != null;
		ServerPlayNetworking.send(player, new DriveStatePayload(true, train.notch(),
				(float) (train.speed() * 3.6), (float) (train.allowedSpeed() * 3.6),
				signal ? authority.aspect() : -1, signal ? (float) authority.distance() : 0,
				train.protection().ats().ordinal(), train.protection().atcActive(), name, (float) train.toStop(),
				departure, (int) Math.round(train.delay())));
	}

	/** Logs trains that have been held at a stop signal for a long time (SPEC §12.5). */
	private static void watchDeadlock(Running running) {
		Train train = running.train;
		if (train.phase() == Train.Phase.RUNNING && train.speed() == 0 && train.authority().aspect() == 0) {
			running.heldAtStop += elapsed;
			if (running.heldAtStop > 300 && !running.deadlockLogged) {
				running.deadlockLogged = true;
				RailMod.LOGGER.warn("Train {} has waited 5 minutes at a stop signal; possible deadlock",
						train.formation().name());
			}
		} else {
			running.heldAtStop = 0;
			running.deadlockLogged = false;
		}
	}

	private static void showSignals(ServerLevel level, TrackNetwork network) {
		SignalSystem system = system(level);
		var occupants = of(level).values().stream().map(r -> r.train.occupant()).toList();
		Map<UUID, Integer> aspects = new HashMap<>();
		for (var marker : network.markers()) {
			if (marker instanceof SignalMarker) {
				aspects.put(marker.id(), Math.min(system.display(network, RoutePlanner.from(network, new RoutePoint(
						marker.segment(), marker.s(), marker.direction() != MarkerDirection.BACKWARD), 2000),
						occupants), msr3.railmod.signal.SignalCaps.cap(level, marker.id())));
			}
		}
		// a train approaching a signal decides what it shows
		for (Running running : of(level).values()) {
			var authority = running.train.authority();
			if (authority.signal() != null && aspects.containsKey(authority.signal())) {
				aspects.put(authority.signal(), authority.aspect());
			}
		}
		ASPECTS.put(level.dimension(), aspects);
		if (!aspects.isEmpty() && !level.players().isEmpty()) {
			var payload = new SignalPayload(aspects);
			level.players().forEach(player -> ServerPlayNetworking.send(player, payload));
		}
	}
}

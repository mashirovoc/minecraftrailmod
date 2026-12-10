package msr3.railmod.road;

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

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.WeakHashMap;

/** Runs the road traffic near players: spawns, moves the seen vehicles, and clears the far ones. */
public final class RoadTraffic {
	private static final int MAX_CARS = 60;
	private static final double NEAR = 160;

	private static final class Traffic {
		final RoadSim sim = new RoadSim(new Random());
		final Map<RoadSim.Car, RoadCarEntity> seen = new IdentityHashMap<>();
		final Map<UUID, Long> spawned = new HashMap<>();
	}

	private static final Map<ServerLevel, Traffic> LEVELS = new WeakHashMap<>();

	private RoadTraffic() {
	}

	static void register() {
		ServerTickEvents.END_WORLD_TICK.register(RoadTraffic::tick);
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> send(handler.getPlayer()));
		ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, from, to) -> send(player));
	}

	public static void sync(ServerLevel level) {
		level.players().forEach(RoadTraffic::send);
	}

	private static void send(ServerPlayer player) {
		if (ServerPlayNetworking.canSend(player, RoadSyncPayload.TYPE)) {
			var data = RoadData.get(player.serverLevel());
			ServerPlayNetworking.send(player, new RoadSyncPayload(data.save(new CompoundTag(), player.registryAccess())));
		}
	}

	private static boolean near(ServerLevel level, Vec at) {
		return level.players().stream().anyMatch(p -> Math.hypot(p.getX() - at.x(), p.getZ() - at.z()) < NEAR);
	}

	private static void tick(ServerLevel level) {
		Traffic traffic = LEVELS.get(level);
		RoadData data = RoadData.get(level);
		TrackNetwork roads = data.lines();
		if (traffic == null) {
			if (data.markers().isEmpty()) {
				return;
			}
			traffic = new Traffic();
			LEVELS.put(level, traffic);
		}
		long now = level.getGameTime();
		for (RoadMarker marker : data.markers().values()) {
			if (marker.kind() == RoadMarker.Kind.SPAWN && traffic.sim.cars().size() < MAX_CARS
					&& now - traffic.spawned.getOrDefault(marker.id(), -100000L) >= marker.interval() * 20L
					&& near(level, marker.position()) && traffic.sim.spawn(roads, marker.position()) != null) {
				traffic.spawned.put(marker.id(), now);
			}
		}
		traffic.sim.step(roads, data.markers(), 0.05);
		traffic.sim.cars().removeIf(car -> !near(level, RoadSim.position(roads, car)));
		var gone = traffic.seen.entrySet().iterator();
		while (gone.hasNext()) {
			var entry = gone.next();
			if (!traffic.sim.cars().contains(entry.getKey())) {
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
			} else if (level.isPositionEntityTicking(BlockPos.containing(at.x(), at.y(), at.z()))) {
				entity = new RoadCarEntity(Roads.CAR, level);
				entity.setPaint(level.random.nextInt(1 << 20));
				entity.moveTo(at.x(), at.y(), at.z(), yaw, pitch);
				level.addFreshEntity(entity);
				traffic.seen.put(car, entity);
			}
		}
	}
}

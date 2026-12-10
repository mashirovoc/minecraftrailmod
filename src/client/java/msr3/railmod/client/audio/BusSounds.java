package msr3.railmod.client.audio;

import msr3.railmod.road.RoadCarEntity;
import msr3.railmod.road.RoadPacks;
import msr3.railmod.road.RoadVehicle;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.ScriptHost;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Engines and doors of the nearest buses, by the pack's sound script. */
public final class BusSounds {
	private static final int HEARD = 3;
	private static final double ENGINE = 48;
	/** The packs are recorded loud. */
	private static final float LOUDNESS = 0.5f;

	private static final class Voice {
		final Map<String, CarSound> loops = new HashMap<>();
		Vec3 at;
		boolean doors;
		double speed;
	}

	private static final Map<Integer, Voice> VOICES = new HashMap<>();
	private static final Map<String, Optional<ScriptHost>> SCRIPTS = new HashMap<>();
	private static long tick;

	private BusSounds() {
	}

	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(BusSounds::tick);
	}

	public static void clear() {
		VOICES.values().forEach(v -> v.loops.values().forEach(CarSound::end));
		VOICES.clear();
		SCRIPTS.clear();
	}

	private static void tick(Minecraft client) {
		if (client.level == null || client.player == null) {
			clear();
			return;
		}
		tick++;
		List<RoadCarEntity> buses = new ArrayList<>();
		for (var entity : client.level.entitiesForRendering()) {
			if (entity instanceof RoadCarEntity bus && bus.bus() && bus.distanceTo(client.player) < ENGINE) {
				buses.add(bus);
			}
		}
		buses.sort(Comparator.comparingDouble(b -> b.distanceTo(client.player)));
		List<RoadCarEntity> heard = buses.subList(0, Math.min(HEARD, buses.size()));
		for (var it = VOICES.entrySet().iterator(); it.hasNext();) {
			var entry = it.next();
			if (heard.stream().noneMatch(b -> b.getId() == entry.getKey())) {
				entry.getValue().loops.values().forEach(CarSound::end);
				it.remove();
			}
		}
		for (RoadCarEntity bus : heard) {
			play(client, bus);
		}
	}

	private static void play(Minecraft client, RoadCarEntity bus) {
		RoadVehicle own = RoadPacks.vehicles().get(bus.vehicle());
		RoadVehicle fallback = RoadPacks.voice();
		Voice voice = VOICES.get(bus.getId());
		if (voice == null) {
			voice = new Voice();
			voice.doors = bus.doors();
			VOICES.put(bus.getId(), voice);
		}
		voice.at = bus.position().add(0, 1.5, 0);
		Voice v = voice;
		RoadVehicle engine = own != null && !own.soundScript().isEmpty() ? own : fallback;
		if (bus.doors() != voice.doors) {
			voice.doors = bus.doors();
			RoadVehicle chime = own != null && !own.doorSound().isEmpty() ? own : fallback;
			byte[] data = chime == null ? null : PackSounds.bytes(chime.pack(), chime.doorSound());
			// a pack may name its own sound wrongly
			if (data == null && fallback != null) {
				data = PackSounds.bytes(fallback.pack(), fallback.doorSound());
			}
			client.getSoundManager().play(CarSound.moving(() -> v.at, SoundEvents.PISTON_EXTEND, data, false, LOUDNESS, 1)
					.heardUpTo(Falloff.DOORS));
		}
		ScriptHost host = engine == null ? null : script(engine);
		if (host == null) {
			return;
		}
		// metres a tick to km/h, and a notch from how it changes
		double speed = Math.hypot(bus.getX() - bus.xo, bus.getZ() - bus.zo) * 72;
		int notch = speed > voice.speed + 0.15 ? 4 : bus.braking() || speed < voice.speed - 0.15 ? -4 : 0;
		voice.speed += (speed - voice.speed) * 0.3;
		var commands = host.sounds(new ScriptHost.State(bus.getId(), tick, new int[19], voice.speed, notch));
		if (commands == null) {
			return;
		}
		for (ScriptHost.Sound command : commands) {
			CarSound playing = v.loops.get(command.sound());
			float volume = Math.max(0, Math.min(1, command.volume())) * LOUDNESS;
			if (command.stop() || volume < 0.02f || !command.loop()) {
				if (playing != null) {
					playing.end();
					v.loops.remove(command.sound());
				}
				continue;
			}
			float pitch = Math.max(0.5f, Math.min(2, command.pitch()));
			if (playing == null || !client.getSoundManager().isActive(playing)) {
				byte[] data = PackSounds.bytes(engine.pack(), command.sound());
				if (data == null) {
					continue;
				}
				playing = CarSound.moving(() -> v.at, null, data, true, volume, pitch).heardUpTo(ENGINE);
				client.getSoundManager().play(playing);
				v.loops.put(command.sound(), playing);
			}
			playing.set(volume, pitch);
		}
	}

	private static ScriptHost script(RoadVehicle vehicle) {
		ScriptHost host = SCRIPTS.computeIfAbsent(vehicle.pack() + "!" + vehicle.soundScript(), key -> {
			try {
				return Optional.of(new ScriptHost(PackFiles.text(PackFiles.read(vehicle.pack(), vehicle.soundScript())),
						vehicle.id()));
			} catch (IOException e) {
				return Optional.empty();
			}
		}).orElse(null);
		return host == null || host.failure() != null ? null : host;
	}
}

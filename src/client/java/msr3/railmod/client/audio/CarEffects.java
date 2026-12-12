package msr3.railmod.client.audio;

import msr3.railmod.RailMod;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.rtm.RtmVehicle;
import msr3.railmod.rtm.ScriptHost;
import msr3.railmod.vehicle.CarEntity;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Once a tick: runs the vehicle scripts (door movement and sounds). Motor and door sounds belong to a train, not
 * to a car: the nearest few trains each have one voice, heard from the car nearest the listener, so that walking
 * through a train changes nothing but where it comes from.
 */
public final class CarEffects {
	private record ScriptKey(Path pack, String file, String model) {
	}

	private static final Map<ScriptKey, Optional<ScriptHost>> SCRIPTS = new HashMap<>();
	private static final Set<ScriptKey> REPORTED = new HashSet<>();
	private static final Map<Integer, List<ScriptHost.Draw>> DRAWS = new HashMap<>();
	/** What one train is sounding. */
	private static final class Voice {
		final Map<String, CarSound> loops = new HashMap<>();
		final Map<String, Long> last = new HashMap<>();
		/** Where the nearest car of the train is; null once the train is gone. */
		Vec3 at;
		boolean horn;
		/** The model whose script is running. */
		String model;
		int lastDoors;
		int soundDoors;
		/** The doors as the chime last saw them. */
		int chimed;
		boolean releasing;
		/** Ticks left in which one-off sounds are dropped, while the script catches up with the doors. */
		int settling = 10;
	}

	private static final Map<Integer, Voice> VOICES = new HashMap<>();
	/** Cars whose horn is being held, until which tick. */
	private static final Map<Integer, Long> HORNS = new HashMap<>();
	/** Trains heard at once. */
	private static final int HEARD = 5;
	private static final Set<Integer> KNOWN = new HashSet<>();
	private static final double HEARING = 96;
	private static long tick;
	/** Names of the sounds started so far, for the in-game test. */
	public static final Set<String> PLAYED = new HashSet<>();

	private CarEffects() {
	}

	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(CarEffects::tick);
	}

	public static void clear() {
		stopSounds();
		SCRIPTS.clear();
		REPORTED.clear();
		DRAWS.clear();
		KNOWN.clear();
		PackSounds.clear();
	}

	/** The sounds the game is actually playing now, for the in-game test. */
	public static List<String> audible() {
		var manager = Minecraft.getInstance().getSoundManager();
		return VOICES.values().stream().flatMap(v -> v.loops.entrySet().stream())
				.filter(e -> manager.isActive(e.getValue())).map(Map.Entry::getKey).toList();
	}

	/** The loudest of those sounds after distance fading, for the in-game test. */
	public static float loudest() {
		var manager = Minecraft.getInstance().getSoundManager();
		return (float) VOICES.values().stream().flatMap(v -> v.loops.values().stream()).filter(manager::isActive)
				.mapToDouble(CarSound::getVolume).max().orElse(0);
	}

	/** What the car's render script drew on the last tick, or null without a script. */
	public static List<ScriptHost.Draw> draws(int car) {
		return DRAWS.get(car);
	}

	private static void tick(Minecraft client) {
		if (client.level == null || client.player == null) {
			if (!KNOWN.isEmpty()) {
				clear();
			}
			return;
		}
		if (client.isPaused()) {
			return;
		}
		tick++;
		Set<Integer> present = new HashSet<>();
		Map<Integer, List<CarEntity>> trains = new HashMap<>();
		for (var entity : client.level.entitiesForRendering()) {
			if (!(entity instanceof CarEntity car)) {
				continue;
			}
			present.add(car.getId());
			if (!DRAWS.containsKey(car.getId()) || car.distanceTo(client.player) < 64 || (tick + car.getId()) % 4 == 0) {
				animate(car);
			}
			// cars of different series coupled together are each heard with their own sounds, from where they are
			trains.computeIfAbsent(car.train() != 0 ? 31 * car.train() + series(car.model()).hashCode() : -car.getId(),
					k -> new ArrayList<>()).add(car);
		}
		for (int gone : KNOWN) {
			if (!present.contains(gone)) {
				DRAWS.remove(gone);
				SCRIPTS.values().forEach(host -> host.ifPresent(h -> h.forget(gone)));
			}
		}
		KNOWN.clear();
		KNOWN.addAll(present);

		voices(client, trains);
	}

	/**
	 * The series a car model belongs to, going by how packs name their cars: the cab and middle cars of one series
	 * ("_mc", "_p0", "-3", or a last digit that counts the cars) give the same name.
	 */
	private static String series(String model) {
		return model.replaceFirst("(_mcp?\\d*|_p\\d+|-\\d+|(?<=\\d)\\d)$", "");
	}

	/** How far the listener is from the nearest car of a train; nothing for the train they are in. */
	private static double away(Minecraft client, List<CarEntity> cars) {
		return cars.stream().mapToDouble(c -> client.player.getVehicle() == c ? 0 : c.distanceTo(client.player)).min()
				.orElse(Double.MAX_VALUE);
	}

	private static void voices(Minecraft client, Map<Integer, List<CarEntity>> trains) {
		List<Integer> heard = trains.keySet().stream().filter(k -> away(client, trains.get(k)) < HEARING)
				.sorted(java.util.Comparator.comparingDouble(k -> away(client, trains.get(k)))).limit(HEARD).toList();
		for (var it = VOICES.entrySet().iterator(); it.hasNext();) {
			var entry = it.next();
			if (!heard.contains(entry.getKey())) {
				silence(entry.getValue());
				SCRIPTS.values().forEach(host -> host.ifPresent(h -> h.forget(entry.getKey())));
				it.remove();
			}
		}
		for (int key : heard) {
			List<CarEntity> cars = trains.get(key);
			// one car speaks for the train, always the same one: its front car, or else the first made
			CarEntity speaker = cars.stream().min(java.util.Comparator.<CarEntity>comparingInt(x -> x.lead() ? 0 : 1)
					.thenComparingInt(CarEntity::getId)).orElseThrow();
			CarEntity closest = cars.stream().min(java.util.Comparator.comparingDouble(
					x -> client.player.getVehicle() == x ? 0 : x.distanceTo(client.player))).orElseThrow();
			Voice voice = VOICES.get(key);
			if (voice == null) {
				voice = new Voice();
				voice.lastDoors = doors(speaker);
				voice.soundDoors = voice.lastDoors;
				voice.chimed = voice.lastDoors;
				VOICES.put(key, voice);
			}
			if (voice.model != null && !voice.model.equals(speaker.model())) {
				silence(voice);
			}
			voice.model = speaker.model();
			voice.horn = cars.stream().anyMatch(x -> HORNS.getOrDefault(x.getId(), 0L) > tick);
			voice.at = new Vec3(closest.getX(), closest.getY() + 1.5, closest.getZ());
			sound(client, key, voice, speaker);
			voice.settling = Math.max(0, voice.settling - 1);
		}
	}

	/** RTM's door state: 1 right, 2 left, 3 both, as seen by the model. */
	private static int doors(CarEntity car) {
		boolean left = car.doorOpen(!car.reversed());
		boolean right = car.doorOpen(car.reversed());
		return (left ? 2 : 0) | (right ? 1 : 0);
	}

	private static ScriptHost.State state(CarEntity car) {
		int[] data = new int[19];
		data[16] = Math.round(60 * car.doorProgress(car.reversed(), 1));
		data[17] = Math.round(60 * car.doorProgress(!car.reversed(), 1));
		data[0] = car.lead() ? 0 : 1;
		data[4] = doors(car);
		data[6] = car.pantographUp() ? 1 : 0; // many packs switch their lamps on this too
		data[11] = car.lights() ? 0 : 1; // RTM's interior light setting: 0 is the lit default
		data[8] = car.sign();
		data[13] = car.end() != 0 ? 1 : 0;
		return new ScriptHost.State(car.getId(), tick, data, car.speed(), car.notch());
	}

	private static boolean scriptsHorn(RtmVehicle vehicle) {
		if (script(vehicle, vehicle.soundScript()) == null) {
			return false;
		}
		try {
			return PackFiles.text(PackFiles.read(vehicle.pack(), vehicle.soundScript())).contains("isPushHorn");
		} catch (IOException e) {
			return false;
		}
	}

	private static ScriptHost script(RtmVehicle vehicle, String file) {
		if (file.isEmpty()) {
			return null;
		}
		ScriptKey key = new ScriptKey(vehicle.pack(), file, vehicle.id());
		ScriptHost host = SCRIPTS.computeIfAbsent(key, k -> {
			try {
				return Optional.of(new ScriptHost(PackFiles.text(PackFiles.read(k.pack(), k.file())), k.model()));
			} catch (IOException e) {
				RailMod.LOGGER.warn("Cannot read script {}: {}", k.file(), e.toString());
				return Optional.empty();
			}
		}).orElse(null);
		if (host != null && host.failure() != null) {
			if (REPORTED.add(key)) {
				RailMod.LOGGER.warn("Script {} switched off: {}", file, host.failure());
			}
			return null;
		}
		return host;
	}

	private static void animate(CarEntity car) {
		RtmVehicle vehicle = RtmPacks.vehicles().get(car.model());
		ScriptHost host = vehicle == null ? null : script(vehicle, vehicle.renderScript());
		List<ScriptHost.Draw> draws = host == null ? null : host.frame(state(car));
		if (draws == null || draws.isEmpty()) {
			DRAWS.remove(car.getId());
		} else {
			DRAWS.put(car.getId(), draws);
		}
	}

	private static void sound(Minecraft client, int key, Voice voice, CarEntity car) {
		RtmVehicle vehicle = RtmPacks.vehicles().get(car.model());
		// the chimes named in the vehicle's own file are played by the mod, as RTM does; scripts only add to them
		boolean chimes = vehicle != null && chime(client, voice, vehicle, doors(car));
		brakes(client, voice, vehicle, car.releasing());
		ScriptHost host = vehicle == null ? null : script(vehicle, vehicle.soundScript());
		if (host != null) {
			// sound scripts expect one side to change at a time: step through in two ticks
			int target = doors(car);
			voice.soundDoors = (voice.soundDoors ^ target) == 3 ? voice.soundDoors ^ 2 : target;
			ScriptHost.State of = state(car);
			// the script keeps its memory by train, not by car
			ScriptHost.State state = new ScriptHost.State(key, of.tick(), of.data(), of.speedKmh(), of.notch());
			state.data()[4] = voice.soundDoors;
			state.data()[18] = voice.horn ? 1 : 0;
			List<ScriptHost.Sound> commands = host.sounds(state);
			if (commands != null) {
				// a script that stops a loop and starts it again in one step means to keep it going
				Set<String> kept = new HashSet<>();
				commands.forEach(c -> {
					if (!c.stop() && c.loop() && c.volume() > 0.02f) {
						kept.add(c.sound());
					}
				});
				commands.stream().filter(c -> !(c.stop() && kept.contains(c.sound())))
						.forEach(command -> apply(client, voice, vehicle, command));
			}
			return;
		}
		// built-in sounds: rolling noise and the doors
		float speed = car.speed();
		loop(client, voice, "rolling", () -> CarSound.moving(() -> voice.at, SoundEvents.MINECART_RIDING, null, true, 0.1f, 1),
				speed < 1 ? 0 : Math.min(0.6f, speed / 100), 0.7f + Math.min(1, speed / 100));
		int doors = doors(car);
		if (voice.settling > 0) {
			voice.lastDoors = doors;
		}
		if (!chimes && doors != voice.lastDoors) {
			var event = (doors & ~voice.lastDoors) != 0 ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE;
			client.getSoundManager().play(CarSound.moving(() -> voice.at, event, null, false, 1, 0.9f).heardUpTo(Falloff.DOORS));
			PLAYED.add(event.location().toString());
			voice.lastDoors = doors;
		}
	}

	/** The brakes letting go as a train moves off: the pack's own sound; nothing if it has none. */
	private static void brakes(Minecraft client, Voice voice, RtmVehicle vehicle, boolean releasing) {
		if (releasing && !voice.releasing && voice.settling == 0 && vehicle != null && !vehicle.brakeRelease().isEmpty()) {
			byte[] data = PackSounds.bytes(vehicle.pack(), vehicle.brakeRelease());
			if (data != null) {
				client.getSoundManager().play(CarSound.moving(() -> voice.at, null, data, false, 1, 1).heardUpTo(Falloff.DOORS));
				PLAYED.add("brake_release");
			}
		}
		voice.releasing = releasing;
	}

	/** Plays the vehicle's door chime when its doors have just moved; false if it has none. */
	private static boolean chime(Minecraft client, Voice voice, RtmVehicle vehicle, int doors) {
		if (vehicle.doorOpen().isEmpty() && vehicle.doorClose().isEmpty()) {
			return false;
		}
		if (voice.settling == 0 && doors != voice.chimed) {
			String name = (doors & ~voice.chimed) != 0 ? vehicle.doorOpen() : vehicle.doorClose();
			byte[] data = name.isEmpty() ? null : PackSounds.bytes(vehicle.pack(), name);
			if (data != null) {
				client.getSoundManager().play(
						CarSound.moving(() -> voice.at, null, data, false, 1, 1).heardUpTo(Falloff.DOORS));
				PLAYED.add(name);
			}
		}
		voice.chimed = doors;
		return true;
	}

	/** The packs' compressors are far louder than the rest of the train: turned down. */
	private static float level(ScriptHost.Sound command) {
		String name = command.sound().toLowerCase(java.util.Locale.ROOT);
		boolean compressor = name.contains("_cp") || name.contains("comp");
		return compressor ? command.volume() * 0.25f : command.volume();
	}

	private static void apply(Minecraft client, Voice voice, RtmVehicle vehicle, ScriptHost.Sound command) {
		if (command.stop()) {
			CarSound playing = voice.loops.remove(command.sound());
			voice.last.remove(command.sound());
			if (playing != null) {
				playing.end();
			}
			return;
		}
		java.util.function.Supplier<CarSound> create = () -> {
			byte[] data = PackSounds.bytes(vehicle.pack(), command.sound());
			return data == null ? null
					: CarSound.moving(() -> voice.at, null, data, command.loop(), level(command), command.pitch());
		};
		if (command.loop()) {
			loop(client, voice, command.sound(), create, level(command), command.pitch());
		} else if (command.volume() > 0.02f) {
			// scripts ask for a one-off sound in every step for as long as it applies (RTM plays it once): play it
			// only when the asking starts, again after a stop or a pause
			Long asked = voice.last.put(command.sound(), tick);
			if (voice.settling > 0 || asked != null && tick - asked <= 10) {
				return;
			}
			CarSound sound = create.get();
			if (sound != null && command.sound().contains("door")) {
				sound.heardUpTo(Falloff.DOORS);
			}
			if (sound != null) {
				client.getSoundManager().play(sound);
				PLAYED.add(command.sound());
				voice.loops.put(command.sound(), sound);
			}
		}
	}

	/** Keeps one looping sound per name, running only while it can be heard. */
	private static void loop(Minecraft client, Voice voice, String name, java.util.function.Supplier<CarSound> create,
			float volume, float pitch) {
		CarSound playing = voice.loops.get(name);
		if (volume <= 0.02f) {
			if (playing != null) {
				playing.end();
				voice.loops.remove(name);
			}
			return;
		}
		if (playing == null || !client.getSoundManager().isActive(playing)) {
			playing = create.get();
			if (playing == null) {
				return;
			}
			playing.set(volume, pitch);
			client.getSoundManager().play(playing);
			PLAYED.add(name);
			voice.loops.put(name, playing);
		} else {
			playing.set(volume, pitch);
		}
	}

	private static void silence(Voice voice) {
		new ArrayList<>(voice.loops.values()).forEach(CarSound::end);
		voice.loops.clear();
	}

	private static void stopSounds() {
		VOICES.values().forEach(CarEffects::silence);
		VOICES.clear();
	}

	public static void horn(int carId) {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null || !(client.level.getEntity(carId) instanceof CarEntity car)) {
			return;
		}
		RtmVehicle vehicle = RtmPacks.vehicles().get(car.model());
		if (vehicle != null && vehicle.horn().isEmpty() && scriptsHorn(vehicle)) {
			// the pack's sound script plays it: hold its horn key for a second
			HORNS.put(carId, tick + 20);
			PLAYED.add("horn");
			return;
		}
		byte[] data = vehicle == null || vehicle.horn().isEmpty() ? null
				: PackSounds.bytes(vehicle.pack(), vehicle.horn());
		client.getSoundManager().play((data != null ? CarSound.ofPack(car, data, false, 1, 1)
				: new CarSound(car, SoundEvents.NOTE_BLOCK_DIDGERIDOO.value(), false, 1, 1.2f)).heardUpTo(Falloff.HORN));
		PLAYED.add("horn");
	}
}

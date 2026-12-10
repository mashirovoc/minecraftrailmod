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
 * Once a tick: runs the vehicle scripts (door movement and sounds). Motor and door
 * sounds are played for one car only, the one ridden or else the nearest, because the
 * game has few channels for streamed sounds.
 */
public final class CarEffects {
	private record ScriptKey(Path pack, String file, String model) {
	}

	private static final Map<ScriptKey, Optional<ScriptHost>> SCRIPTS = new HashMap<>();
	private static final Set<ScriptKey> REPORTED = new HashSet<>();
	private static final Map<Integer, List<ScriptHost.Draw>> DRAWS = new HashMap<>();
	private static final Map<String, CarSound> LOOPS = new HashMap<>();
	private static final Map<String, Long> LAST = new HashMap<>();
	private static final Set<Integer> KNOWN = new HashSet<>();
	private static final double HEARING = 96;
	private static long tick;
	private static int soundCar = -1;
	private static int lastDoors;
	private static int soundDoors;
	/** Ticks left in which one-off sounds are dropped, after turning to another car. */
	private static int settling;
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
		return LOOPS.entrySet().stream().filter(e -> manager.isActive(e.getValue())).map(Map.Entry::getKey).toList();
	}

	/** The loudest of those sounds after distance fading, for the in-game test. */
	public static float loudest() {
		var manager = Minecraft.getInstance().getSoundManager();
		return (float) LOOPS.values().stream().filter(manager::isActive).mapToDouble(CarSound::getVolume).max().orElse(0);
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
		CarEntity nearest = null;
		for (var entity : client.level.entitiesForRendering()) {
			if (!(entity instanceof CarEntity car)) {
				continue;
			}
			present.add(car.getId());
			if (!DRAWS.containsKey(car.getId()) || car.distanceTo(client.player) < 64 || (tick + car.getId()) % 4 == 0) {
				animate(car);
			}
			if (client.player.getVehicle() == car) {
				nearest = car;
			} else if (client.player.getVehicle() != nearest || nearest == null) {
				double distance = car.distanceTo(client.player);
				if (distance < HEARING && (nearest == null || distance < nearest.distanceTo(client.player))) {
					nearest = car;
				}
			}
		}
		for (int gone : KNOWN) {
			if (!present.contains(gone)) {
				DRAWS.remove(gone);
				SCRIPTS.values().forEach(host -> host.ifPresent(h -> h.forget(gone)));
			}
		}
		KNOWN.clear();
		KNOWN.addAll(present);

		int next = nearest == null ? -1 : nearest.getId();
		if (next != soundCar) {
			stopSounds();
			soundCar = next;
			// a script remembers each car's doors from before: let it catch up in silence
			settling = 10;
			lastDoors = nearest == null ? 0 : doors(nearest);
			soundDoors = lastDoors;
		}
		if (nearest != null) {
			sound(client, nearest);
			settling = Math.max(0, settling - 1);
		}
	}

	/** RTM's door state: 1 right, 2 left, 3 both, as seen by the model. */
	private static int doors(CarEntity car) {
		boolean left = car.doorOpen(!car.reversed());
		boolean right = car.doorOpen(car.reversed());
		return (left ? 2 : 0) | (right ? 1 : 0);
	}

	private static ScriptHost.State state(CarEntity car) {
		int[] data = new int[16];
		data[0] = car.lead() ? 0 : 1;
		data[4] = doors(car);
		data[6] = 1; // pantograph up, which many packs use to switch the lights on
		data[8] = car.sign();
		data[13] = car.end() != 0 ? 1 : 0;
		return new ScriptHost.State(car.getId(), tick, data, car.speed(), car.notch());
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

	private static void sound(Minecraft client, CarEntity car) {
		RtmVehicle vehicle = RtmPacks.vehicles().get(car.model());
		ScriptHost host = vehicle == null ? null : script(vehicle, vehicle.soundScript());
		if (host != null) {
			// sound scripts expect one side to change at a time: step through in two ticks
			int target = doors(car);
			soundDoors = (soundDoors ^ target) == 3 ? soundDoors ^ 2 : target;
			ScriptHost.State state = state(car);
			state.data()[4] = soundDoors;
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
						.forEach(command -> apply(client, car, vehicle, command));
			}
			return;
		}
		// built-in sounds: rolling noise and the doors
		float speed = car.speed();
		loop(client, "rolling", () -> new CarSound(car, SoundEvents.MINECART_RIDING, true, 0.1f, 1),
				speed < 1 ? 0 : Math.min(0.6f, speed / 100), 0.7f + Math.min(1, speed / 100));
		int doors = doors(car);
		if (settling > 0) {
			lastDoors = doors;
		}
		if (doors != lastDoors) {
			var event = (doors & ~lastDoors) != 0 ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE;
			client.getSoundManager().play(new CarSound(car, event, false, 1, 0.9f).heardUpTo(Falloff.DOORS));
			PLAYED.add(event.location().toString());
			lastDoors = doors;
		}
	}

	/** The packs' compressors are far louder than the rest of the train: turned down. */
	private static float level(ScriptHost.Sound command) {
		String name = command.sound().toLowerCase(java.util.Locale.ROOT);
		boolean compressor = name.contains("_cp") || name.contains("comp");
		return compressor ? command.volume() * 0.25f : command.volume();
	}

	private static void apply(Minecraft client, CarEntity car, RtmVehicle vehicle, ScriptHost.Sound command) {
		if (command.stop()) {
			CarSound playing = LOOPS.remove(command.sound());
			if (playing != null) {
				playing.end();
			}
			return;
		}
		java.util.function.Supplier<CarSound> create = () -> {
			byte[] data = PackSounds.bytes(vehicle.pack(), command.sound());
			return data == null ? null
					: CarSound.ofPack(car, data, command.loop(), level(command), command.pitch());
		};
		if (command.loop()) {
			loop(client, command.sound(), create, level(command), command.pitch());
		} else if (command.volume() > 0.02f && settling == 0 && tick - LAST.getOrDefault(command.sound(), -1000L) > 60) {
			// the same one-off sound is not repeated within three seconds: a script may ask for it every step
			LAST.put(command.sound(), tick);
			CarSound sound = create.get();
			if (sound != null && command.sound().contains("door")) {
				sound.heardUpTo(Falloff.DOORS);
			}
			if (sound != null) {
				client.getSoundManager().play(sound);
				PLAYED.add(command.sound());
				LOOPS.put(command.sound(), sound);
			}
		}
	}

	/** Keeps one looping sound per name, running only while it can be heard. */
	private static void loop(Minecraft client, String name, java.util.function.Supplier<CarSound> create,
			float volume, float pitch) {
		CarSound playing = LOOPS.get(name);
		if (volume <= 0.02f) {
			if (playing != null) {
				playing.end();
				LOOPS.remove(name);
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
			LOOPS.put(name, playing);
		} else {
			playing.set(volume, pitch);
		}
	}

	private static void stopSounds() {
		new ArrayList<>(LOOPS.values()).forEach(CarSound::end);
		LOOPS.clear();
	}

	public static void horn(int carId) {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null || !(client.level.getEntity(carId) instanceof CarEntity car)) {
			return;
		}
		RtmVehicle vehicle = RtmPacks.vehicles().get(car.model());
		byte[] data = vehicle == null || vehicle.horn().isEmpty() ? null
				: PackSounds.bytes(vehicle.pack(), vehicle.horn());
		client.getSoundManager().play((data != null ? CarSound.ofPack(car, data, false, 1, 1)
				: new CarSound(car, SoundEvents.NOTE_BLOCK_DIDGERIDOO.value(), false, 1, 1.2f)).heardUpTo(Falloff.HORN));
		PLAYED.add("horn");
	}
}

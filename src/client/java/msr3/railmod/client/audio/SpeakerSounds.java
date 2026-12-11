package msr3.railmod.client.audio;

import msr3.railmod.sound.PlaySoundsPayload;
import msr3.railmod.sound.SoundPacks;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** Plays what speakers are told to: each speaker's sounds one after the other, fading with distance. */
public final class SpeakerSounds {
	private static final class Speaker {
		final Deque<String> waiting = new ArrayDeque<>();
		/** Played over again while looping; empty otherwise. */
		java.util.List<String> again = java.util.List.of();
		CarSound playing;
		int since;
		/** Ticks since a looping sound was last asked for. */
		int unasked;
		float volume = 1;
		float range = 64;
	}

	private record Channel(BlockPos pos, int channel) {
	}

	private static final Map<Channel, Speaker> SPEAKERS = new HashMap<>();
	private static final int MAX_WAITING = 32;

	private SpeakerSounds() {
	}

	/** Lets the settings screen hear a sound. */
	public static void preview(String key, float volume) {
		Minecraft client = Minecraft.getInstance();
		byte[] data = SoundPacks.bytes(key);
		if (data != null && client.player != null) {
			stopPreview();
			trying = CarSound.at(client.player.position(), SoundEvents.NOTE_BLOCK_BELL.value(), data, volume, 1)
					.heardUpTo(Falloff.DOORS);
			client.getSoundManager().play(trying);
		}
	}

	public static void stopPreview() {
		if (trying != null) {
			trying.end();
			trying = null;
		}
	}

	private static CarSound trying;

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(PlaySoundsPayload.TYPE, (payload, context) -> {
			Speaker speaker = SPEAKERS.computeIfAbsent(new Channel(payload.pos(), payload.channel()), p -> new Speaker());
			if (payload.sounds().isEmpty()) {
				speaker.waiting.clear();
				speaker.again = java.util.List.of();
				if (speaker.playing != null) {
					speaker.playing.end();
				}
				return;
			}
			speaker.volume = payload.volume();
			speaker.range = payload.range();
			speaker.unasked = 0;
			// asked for again while already going round: carry on as it is
			if (payload.loop() && speaker.again.equals(payload.sounds())) {
				return;
			}
			speaker.again = payload.loop() ? java.util.List.copyOf(payload.sounds()) : java.util.List.of();
			payload.sounds().forEach(s -> {
				if (speaker.waiting.size() < MAX_WAITING) {
					speaker.waiting.add(s);
				}
			});
		});
		ClientTickEvents.END_CLIENT_TICK.register(SpeakerSounds::tick);
	}

	private static void tick(Minecraft client) {
		if (client.level == null) {
			SPEAKERS.clear();
			return;
		}
		for (var it = SPEAKERS.entrySet().iterator(); it.hasNext();) {
			var entry = it.next();
			Speaker speaker = entry.getValue();
			// a loop nobody has asked for in a while has been left behind: end it
			if (!speaker.again.isEmpty() && !client.isPaused() && ++speaker.unasked > 80) {
				speaker.again = java.util.List.of();
				speaker.waiting.clear();
				if (speaker.playing != null) {
					speaker.playing.end();
				}
				it.remove();
				continue;
			}
			// a sound just started may not be counted as playing yet
			if (speaker.playing != null && (++speaker.since < 10 || client.getSoundManager().isActive(speaker.playing))) {
				continue;
			}
			speaker.playing = null;
			if (speaker.waiting.isEmpty()) {
				speaker.waiting.addAll(speaker.again);
			}
			String next = speaker.waiting.poll();
			if (next == null) {
				it.remove();
				continue;
			}
			byte[] data = SoundPacks.bytes(next);
			if (data != null) {
				speaker.playing = CarSound.at(entry.getKey().pos().getCenter(), SoundEvents.NOTE_BLOCK_BELL.value(), data, speaker.volume, 1)
						.heardUpTo(speaker.range);
				speaker.since = 0;
				client.getSoundManager().play(speaker.playing);
			}
		}
	}
}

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
		CarSound playing;
		int since;
	}

	private static final Map<BlockPos, Speaker> SPEAKERS = new HashMap<>();
	private static final int MAX_WAITING = 32;

	private SpeakerSounds() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(PlaySoundsPayload.TYPE, (payload, context) -> {
			Speaker speaker = SPEAKERS.computeIfAbsent(payload.pos(), p -> new Speaker());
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
			// a sound just started may not be counted as playing yet
			if (speaker.playing != null && (++speaker.since < 10 || client.getSoundManager().isActive(speaker.playing))) {
				continue;
			}
			speaker.playing = null;
			String next = speaker.waiting.poll();
			if (next == null) {
				it.remove();
				continue;
			}
			byte[] data = SoundPacks.bytes(next);
			if (data != null) {
				speaker.playing = CarSound.at(entry.getKey().getCenter(), SoundEvents.NOTE_BLOCK_BELL.value(), data, 1, 1)
						.heardUpTo(Falloff.DOORS * 2);
				speaker.since = 0;
				client.getSoundManager().play(speaker.playing);
			}
		}
	}
}

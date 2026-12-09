package msr3.railmod.client.audio;

import msr3.railmod.fare.GateSoundPayload;
import msr3.railmod.fare.MachineEntity;
import msr3.railmod.rtm.RtmPacks;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;

/** The gate's chime (or its pack's sound) and the buzz when it refuses. */
public final class GateSounds {
	private GateSounds() {
	}

	/** A platform door opening or closing, heard a short way off. */
	public static void door(msr3.railmod.station.DoorSoundPayload payload) {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) {
			return;
		}
		var event = payload.open() ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.IRON_TRAPDOOR_CLOSE;
		client.getSoundManager().play(CarSound.at(payload.pos().getCenter(), event, null, 0.8f, 0.9f)
				.heardUpTo(Falloff.DOORS));
		CarEffects.PLAYED.add(event.location().toString());
	}

	public static void play(GateSoundPayload payload) {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) {
			return;
		}
		var machine = client.level.getBlockEntity(payload.pos()) instanceof MachineEntity entity
				? RtmPacks.machines().get(entity.model()) : null;
		byte[] data = payload.refused() || machine == null || machine.sound().isEmpty() ? null
				: PackSounds.bytes(machine.pack(), machine.sound());
		var fallback = payload.refused() ? SoundEvents.NOTE_BLOCK_BASS.value() : SoundEvents.NOTE_BLOCK_CHIME.value();
		float pitch = data != null ? 1 : payload.refused() ? 0.6f : 1.6f;
		client.getSoundManager().play(CarSound.at(payload.pos().getCenter(), fallback, data, 1, pitch)
				.heardUpTo(Falloff.DOORS));
		CarEffects.PLAYED.add(data != null ? machine.sound() : fallback.location().toString());
	}
}

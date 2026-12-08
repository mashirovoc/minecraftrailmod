package msr3.railmod.client.audio;

import msr3.railmod.RailMod;
import msr3.railmod.vehicle.CarEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.LoopingAudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/**
 * A sound that follows a car. With data it streams a pack's .ogg through Fabric's
 * custom audio stream; without, it plays the given game sound.
 */
final class CarSound extends AbstractTickableSoundInstance {
	private static final SoundEvent PACK =
			SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "pack_sound"));

	private final CarEntity car;
	private final byte[] data;
	private float base;
	private double range = 64;

	CarSound(CarEntity car, SoundEvent event, boolean loop, float volume, float pitch) {
		this(car, event, null, loop, volume, pitch);
	}

	static CarSound ofPack(CarEntity car, byte[] data, boolean loop, float volume, float pitch) {
		return new CarSound(car, PACK, data, loop, volume, pitch);
	}

	private CarSound(CarEntity car, SoundEvent event, byte[] data, boolean loop, float volume, float pitch) {
		super(event, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
		this.car = car;
		this.data = data;
		this.looping = loop;
		this.delay = 0;
		this.attenuation = SoundInstance.Attenuation.NONE;
		set(volume, pitch);
		follow();
	}

	void set(float volume, float pitch) {
		this.base = Math.max(0, Math.min(1, volume));
		this.pitch = pitch;
	}

	/** Full within a car length or so, silent at the range, falling off quickly at first. */
	static double gain(double distance, double range) {
		if (distance <= 6) {
			return 1;
		}
		double rest = Math.max(0, 1 - (distance - 6) / (range - 6));
		return rest * rest;
	}

	CarSound heardUpTo(double metres) {
		range = metres;
		follow();
		return this;
	}

	/** A sound that is out of earshot still runs, so it is there when the train comes closer. */
	@Override
	public boolean canStartSilent() {
		return true;
	}

	void end() {
		stop();
	}

	private void follow() {
		x = car.getX();
		y = car.getY() + 1.5;
		z = car.getZ();
		var listener = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
		double distance = Math.sqrt(listener.distanceToSqr(x, y, z));
		volume = base * (float) gain(distance, range);
	}

	@Override
	public void tick() {
		if (car.isRemoved()) {
			stop();
		} else {
			follow();
		}
	}

	@Override
	public CompletableFuture<AudioStream> getAudioStream(SoundBufferLibrary loader, ResourceLocation id,
			boolean repeatInstantly) {
		if (data == null) {
			return super.getAudioStream(loader, id, repeatInstantly);
		}
		try {
			AudioStream stream = repeatInstantly
					? new LoopingAudioStream(JOrbisAudioStream::new, new ByteArrayInputStream(data))
					: new JOrbisAudioStream(new ByteArrayInputStream(data));
			return CompletableFuture.completedFuture(stream);
		} catch (IOException e) {
			return CompletableFuture.failedFuture(e);
		}
	}
}

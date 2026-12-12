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
import net.minecraft.world.phys.Vec3;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * A sound that follows a car. With data it streams a pack's .ogg through Fabric's
 * custom audio stream; without, it plays the given game sound.
 */
final class CarSound extends AbstractTickableSoundInstance {
	private static final SoundEvent PACK =
			SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "pack_sound"));

	/** Where the sound is now; null once its source is gone. */
	private final Supplier<Vec3> at;
	private final byte[] data;
	private float base;
	private double range = Falloff.RUNNING;
	/** What the surroundings leave of it (walls, a train body), set by SoundSpace. */
	private float space = 1;

	CarSound(CarEntity car, SoundEvent event, boolean loop, float volume, float pitch) {
		this(on(car), event, null, loop, volume, pitch);
	}

	static CarSound ofPack(CarEntity car, byte[] data, boolean loop, float volume, float pitch) {
		return new CarSound(on(car), PACK, data, loop, volume, pitch);
	}

	/** A sound whose place is asked for every tick, such as a train that is heard from its nearest car. */
	static CarSound moving(Supplier<Vec3> at, SoundEvent event, byte[] data, boolean loop, float volume, float pitch) {
		return new CarSound(at, data == null ? event : PACK, data, loop, volume, pitch);
	}

	/** A one-off sound at a fixed place: a pack's data, or else the game sound. */
	static CarSound at(Vec3 place, SoundEvent fallback, byte[] data, float volume, float pitch) {
		return new CarSound(() -> place, data == null ? fallback : PACK, data, false, volume, pitch);
	}

	private static Supplier<Vec3> on(CarEntity car) {
		return () -> car.isRemoved() ? null : new Vec3(car.getX(), car.getY() + 1.5, car.getZ());
	}

	private CarSound(Supplier<Vec3> at, SoundEvent event, byte[] data, boolean loop, float volume, float pitch) {
		super(event, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
		this.at = at;
		this.data = data;
		this.looping = loop;
		this.delay = 0;
		this.attenuation = SoundInstance.Attenuation.NONE;
		set(volume, pitch);
		follow();
		SoundSpace.PLAYING.add(this);
	}

	Vec3 place() {
		return new Vec3(x, y, z);
	}

	void space(float next) {
		space = next;
	}


	void set(float volume, float pitch) {
		this.base = Math.max(0, Math.min(1, volume));
		this.pitch = pitch;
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
		Vec3 place = at.get();
		if (place == null) {
			stop();
			return;
		}
		x = place.x;
		y = place.y;
		z = place.z;
		var listener = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
		double distance = Math.sqrt(listener.distanceToSqr(x, y, z));
		volume = base * (float) Falloff.gain(distance, range) * space;
	}

	@Override
	public void tick() {
		follow();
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

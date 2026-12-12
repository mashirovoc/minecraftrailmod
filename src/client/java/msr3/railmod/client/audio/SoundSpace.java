package msr3.railmod.client.audio;

import msr3.railmod.client.ClientConfig;
import msr3.railmod.client.mixin.ChannelAccessor;
import msr3.railmod.client.mixin.SoundEngineAccessor;
import msr3.railmod.client.mixin.SoundManagerAccessor;
import msr3.railmod.vehicle.CarEntity;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sound as the places it travels through shape it. The listener's surroundings are felt out with rays: a closed
 * place such as a tunnel or a cellar rings (a reverb, longer the bigger and harder the place), open country does
 * not. Each sound loses its high notes with distance, as air takes them, and more behind walls and ground, and
 * when the listener rides in a train, the world outside is muffled by its body. All of it is a setting (see
 * /railaudio) and does nothing on a sound device without effects.
 */
public final class SoundSpace {
	/** How far the rays reach, metres. */
	private static final double REACH = 40;
	/** Sounds in play that the mod made. */
	static final Set<CarSound> PLAYING = ConcurrentHashMap.newKeySet();

	private static boolean on = true;
	private static double strength = 1;

	// the surroundings, eased towards what was found
	private static double enclosure;
	private static double size = 20;
	private static double tunnel;
	private static double decay = 0.1;
	private static int tick;

	private SoundSpace() {
	}

	public static void register() {
		on = ClientConfig.bool("spatialAudio", true);
		strength = Mth.clamp(ClientConfig.number("reverbStrength", 1), 0, 2);
		ClientTickEvents.END_CLIENT_TICK.register(SoundSpace::tick);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(
				ClientCommandManager.literal("railaudio")
						.executes(context -> {
							ClientConfig.set("spatialAudio", on = !on);
							context.getSource().sendFeedback(Component.literal(on ? "音の空間表現: オン" : "音の空間表現: オフ"));
							return 1;
						})
						.then(ClientCommandManager.argument("strength", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0, 2))
								.executes(context -> {
									strength = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(context, "strength");
									ClientConfig.set("reverbStrength", strength);
									ClientConfig.set("spatialAudio", on = strength > 0);
									context.getSource().sendFeedback(Component.literal("反響の強さ: " + strength + "(0でオフ、1が標準、最大2)"));
									return 1;
								}))));
	}

	/** How loud a sound arrives behind what is between, 0 to 1, and how many of its high notes. */
	private record Path(float gain, float hf) {
		static final Path OPEN = new Path(1, 1);
	}

	private static void tick(Minecraft client) {
		tick++;
		PLAYING.removeIf(CarSound::isStopped);
		if (client.level == null || client.player == null || PLAYING.isEmpty()) {
			return;
		}
		Vec3 ear = client.gameRenderer.getMainCamera().getPosition();
		if (tick % 5 == 0) {
			survey(client.level, ear);
		}
		var engine = ((SoundManagerAccessor) client.getSoundManager()).msr3$engine();
		var channels = ((SoundEngineAccessor) engine).msr3$channels();
		boolean riding = client.player.getVehicle() instanceof CarEntity;
		int n = 0;
		for (CarSound sound : PLAYING) {
			// a few sounds each tick, the rest in turn
			if ((n++ + tick) % 4 != 0) {
				continue;
			}
			float distance = (float) ear.distanceTo(sound.place());
			Path path = on ? pathTo(client.level, ear, sound.place(), distance, riding) : Path.OPEN;
			sound.space(on ? path.gain() : 1);
			var handle = channels.get(sound);
			if (handle == null || handle.isStopped()) {
				continue;
			}
			float hf = on ? (float) Math.exp(-distance / 90.0) * path.hf() : 1;
			// more of a far sound is room than of a near one, and none of it in the open
			float send = on ? (float) (wet() * Mth.clamp(0.35 + distance / 40.0, 0.35, 1)) : 0;
			float sendHf = on ? Math.max(0.2f, hf) : 1;
			handle.execute(channel -> {
				Efx.init();
				if (Efx.available()) {
					Efx.voice(((ChannelAccessor) channel).msr3$source(), 1, hf, send, sendHf);
					Efx.reverb((float) decay, 1, 1.0f + (float) tunnel * 1.5f, 0.6f + (float) tunnel * 0.6f,
							(float) Mth.clamp(size / 343 * 2, 0.005, 0.1), (float) Mth.clamp(0.011 + size / 343, 0.011, 0.08),
							0.8f - (float) tunnel * 0.3f, 1);
				}
			});
		}
	}

	/** How much of the sound goes to the reverb at most: none in the open, most in a tunnel. */
	private static double wet() {
		return Mth.clamp(Math.pow(enclosure, 1.2) * 0.9 * strength, 0, 1);
	}

	/** Feels out the surroundings: rays in all directions, how many meet something and how far off. */
	private static void survey(ClientLevel level, Vec3 ear) {
		double hits = 0;
		double distances = 0;
		int total = 0;
		int escapedAlong = 0;
		double sideHits = 0;
		int sides = 0;
		Vec3[] rays = new Vec3[26];
		int count = 0;
		for (int i = 0; i < 12; i++) {
			double a = i * Math.PI / 6;
			rays[count++] = new Vec3(Math.cos(a), 0, Math.sin(a));
		}
		for (int i = 0; i < 8; i++) {
			double a = i * Math.PI / 4 + 0.39;
			rays[count++] = new Vec3(Math.cos(a) * 0.7, 0.7, Math.sin(a) * 0.7);
		}
		rays[count++] = new Vec3(0, 1, 0);
		rays[count++] = new Vec3(0, -1, 0);
		for (int i = 0; i < 4; i++) {
			double a = i * Math.PI / 2 + 0.78;
			rays[count++] = new Vec3(Math.cos(a) * 0.7, -0.7, Math.sin(a) * 0.7);
		}
		for (int i = 0; i < count; i++) {
			Vec3 end = ear.add(rays[i].scale(REACH));
			var hit = level.clip(new ClipContext(ear, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
					Minecraft.getInstance().player));
			total++;
			boolean level_ = Math.abs(rays[i].y) < 0.01;
			if (hit.getType() == HitResult.Type.BLOCK) {
				double d = hit.getLocation().distanceTo(ear);
				hits++;
				distances += d;
				if (level_) {
					sides++;
					sideHits += d < 8 ? 1 : 0;
				}
			} else if (level_) {
				escapedAlong++;
			}
		}
		double found = hits / total;
		double mean = hits == 0 ? REACH : distances / hits;
		// open to a long way off along the ground with close walls either side and a roof: a tunnel, or a street between
		// high walls; the sky (no roof) takes most of it away
		boolean roof = level.getBlockState(net.minecraft.core.BlockPos.containing(ear.x, ear.y + 1, ear.z)).canOcclude()
				|| !level.canSeeSky(net.minecraft.core.BlockPos.containing(ear));
		double lengthwise = escapedAlong >= 2 && sides > 0 && sideHits >= 4 && roof ? 1 : 0;
		double closed = Mth.clamp((found - 0.35) / 0.55, 0, 1) * (roof ? 1 : 0.35);
		// hard, big places ring for long: a rough form of Sabine's rule
		double rings = 0.2 + 0.09 * Math.min(mean, 30) * closed + lengthwise * 1.8;
		enclosure += (Math.max(closed, lengthwise * 0.85) - enclosure) * 0.2;
		size += (Math.min(mean, 30) - size) * 0.2;
		tunnel += (lengthwise - tunnel) * 0.2;
		decay += (Mth.clamp(rings, 0.1, 6) - decay) * 0.2;
	}

	/** What walls and ground between a sound and the listener do to it. */
	private static Path pathTo(ClientLevel level, Vec3 ear, Vec3 at, float distance, boolean riding) {
		float gain = 1;
		float hf = 1;
		if (distance > 0.5) {
			Vec3 step = at.subtract(ear).normalize().scale(0.5);
			Vec3 p = ear;
			boolean inside = false;
			int walls = 0;
			int samples = (int) Math.min(120, distance * 2);
			for (int i = 0; i < samples; i++) {
				p = p.add(step);
				BlockState state = level.getBlockState(net.minecraft.core.BlockPos.containing(p));
				boolean solid = state.canOcclude();
				if (solid && !inside) {
					walls++;
				}
				inside = solid;
			}
			walls = Math.min(walls, 4);
			gain *= (float) Math.pow(0.6, walls);
			hf *= (float) Math.pow(0.3, walls);
		}
		// in a train, what is outside comes through its body
		if (riding && distance > 14) {
			gain *= 0.7f;
			hf *= 0.45f;
		}
		return new Path(gain, hf);
	}
}

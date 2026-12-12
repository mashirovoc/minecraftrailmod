package msr3.railmod.client.audio;

import msr3.railmod.RailMod;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;

import java.util.HashMap;
import java.util.Map;

/**
 * OpenAL's effects (EFX) as far as this mod needs them: one reverb that all its sounds are sent to, and for each
 * sound a low-pass filter (the high notes that distance, walls and enclosure take away) and a send level.
 * Everything here runs on the sound thread, where the game keeps its voices. If the device has no effects,
 * nothing is done.
 */
final class Efx {
	private static boolean tried;
	private static boolean available;
	private static int slot;
	private static int effect;
	/** Each voice's two filters: direct sound, and what is sent to the reverb. */
	private static final Map<Integer, int[]> FILTERS = new HashMap<>();

	private Efx() {
	}

	static boolean available() {
		return available;
	}

	/** Sets the effects up the first time; call on the sound thread. */
	static void init() {
		if (tried) {
			return;
		}
		tried = true;
		try {
			long context = ALC10.alcGetCurrentContext();
			long device = ALC10.alcGetContextsDevice(context);
			if (context == 0 || !ALC10.alcIsExtensionPresent(device, "ALC_EXT_EFX")) {
				RailMod.LOGGER.info("Spatial sound: the sound device has no effects (EFX); sound is only shaped by distance");
				return;
			}
			AL10.alGetError();
			effect = EXTEfx.alGenEffects();
			EXTEfx.alEffecti(effect, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_EAXREVERB);
			if (AL10.alGetError() != AL10.AL_NO_ERROR) {
				EXTEfx.alEffecti(effect, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_REVERB);
			}
			slot = EXTEfx.alGenAuxiliaryEffectSlots();
			EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, effect);
			available = AL10.alGetError() == AL10.AL_NO_ERROR;
			RailMod.LOGGER.info("Spatial sound: effects {}", available ? "ready" : "could not be set up");
		} catch (Throwable e) {
			available = false;
			RailMod.LOGGER.warn("Spatial sound: effects are not usable: {}", e.toString());
		}
	}

	/** The reverb of the surroundings: how long it rings, how much comes back early and late, how bright. */
	static void reverb(float decay, float gain, float lateGain, float reflectionsGain, float reflectionsDelay,
			float lateDelay, float hfRatio, float diffusion) {
		if (!available) {
			return;
		}
		try {
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_TIME, clamp(decay, 0.1f, 20));
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAIN, clamp(gain, 0, 1));
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LATE_REVERB_GAIN, clamp(lateGain, 0, 10));
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_REFLECTIONS_GAIN, clamp(reflectionsGain, 0, 3.16f));
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_REFLECTIONS_DELAY, clamp(reflectionsDelay, 0, 0.3f));
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LATE_REVERB_DELAY, clamp(lateDelay, 0, 0.1f));
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_HFRATIO, clamp(hfRatio, 0.1f, 2));
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DIFFUSION, clamp(diffusion, 0, 1));
			EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, effect);
			AL10.alGetError();
		} catch (Throwable e) {
			available = false;
			RailMod.LOGGER.warn("Spatial sound: effects stopped: {}", e.toString());
		}
	}

	/**
	 * Shapes one voice: direct is how much of its sound arrives and hf how much of its high notes; send is how much
	 * of it goes to the reverb (and sendHf of the high notes of that).
	 */
	static void voice(int source, float direct, float hf, float send, float sendHf) {
		if (!available) {
			return;
		}
		try {
			int[] filters = FILTERS.computeIfAbsent(source, s -> {
				int a = EXTEfx.alGenFilters();
				int b = EXTEfx.alGenFilters();
				EXTEfx.alFilteri(a, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
				EXTEfx.alFilteri(b, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
				return new int[] {a, b};
			});
			EXTEfx.alFilterf(filters[0], EXTEfx.AL_LOWPASS_GAIN, clamp(direct, 0, 1));
			EXTEfx.alFilterf(filters[0], EXTEfx.AL_LOWPASS_GAINHF, clamp(hf, 0, 1));
			AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, filters[0]);
			EXTEfx.alFilterf(filters[1], EXTEfx.AL_LOWPASS_GAIN, clamp(send, 0, 1));
			EXTEfx.alFilterf(filters[1], EXTEfx.AL_LOWPASS_GAINHF, clamp(sendHf, 0, 1));
			org.lwjgl.openal.AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, slot, 0, filters[1]);
			AL10.alGetError();
		} catch (Throwable e) {
			available = false;
			RailMod.LOGGER.warn("Spatial sound: a voice could not be shaped, effects off: {}", e.toString());
		}
	}

	private static float clamp(float v, float lo, float hi) {
		return Math.max(lo, Math.min(hi, v));
	}
}

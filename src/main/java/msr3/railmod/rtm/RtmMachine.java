package msr3.railmod.rtm;

import msr3.railmod.track.Vec;

import java.nio.file.Path;

/**
 * A station fitting of a pack: a ticket gate ("Turnstile"), vending machine ("Vendor"),
 * platform door ("Gate") or signal. lightTexture draws the lit parts; sound plays when a
 * gate opens; bodyPos is where a signal's head turns.
 */
public record RtmMachine(String id, Path pack, RtmVehicle.Part model, String renderScript, Kind kind,
		String lightTexture, String sound, Vec bodyPos) {
	public enum Kind {
		TURNSTILE, VENDOR, PLATFORM_DOOR, SIGNAL
	}

	/** A ticket gate. */
	public boolean gate() {
		return kind == Kind.TURNSTILE;
	}
}

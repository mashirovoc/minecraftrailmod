package msr3.railmod.rtm;

import java.nio.file.Path;

/**
 * A station machine of a pack: a ticket gate ("Turnstile") or vending machine
 * ("Vendor"). lightTexture draws the lit parts; sound plays when a gate opens.
 */
public record RtmMachine(String id, Path pack, RtmVehicle.Part model, String renderScript, boolean gate,
		String lightTexture, String sound) {
}

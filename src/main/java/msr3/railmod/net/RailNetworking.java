package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

public final class RailNetworking {
	private RailNetworking() {
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(ServerTimePayload.TYPE, ServerTimePayload.CODEC);

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			if (ServerPlayNetworking.canSend(handler, ServerTimePayload.TYPE)) {
				sender.sendPacket(new ServerTimePayload(System.currentTimeMillis(), RailMod.config().timezone));
			}
		});
	}
}

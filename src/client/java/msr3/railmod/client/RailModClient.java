package msr3.railmod.client;

import msr3.railmod.net.ServerTimePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class RailModClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(ServerTimePayload.TYPE,
				(payload, context) -> ServerClock.sync(payload.epochMillis(), payload.zone()));
	}
}

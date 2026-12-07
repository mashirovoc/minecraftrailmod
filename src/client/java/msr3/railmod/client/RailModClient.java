package msr3.railmod.client;

import msr3.railmod.client.gui.MarkerScreen;
import msr3.railmod.client.render.TrackRenderer;
import msr3.railmod.item.MarkerToolItem;
import msr3.railmod.net.NetworkSyncPayload;
import msr3.railmod.net.ServerTimePayload;
import msr3.railmod.net.ToolStatePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;

public final class RailModClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(ServerTimePayload.TYPE,
				(payload, context) -> ServerClock.sync(payload.epochMillis(), payload.zone()));
		ClientPlayNetworking.registerGlobalReceiver(NetworkSyncPayload.TYPE,
				(payload, context) -> ClientTrack.apply(payload));
		ClientPlayNetworking.registerGlobalReceiver(ToolStatePayload.TYPE,
				(payload, context) -> ClientTrack.setStart(payload.start().orElse(null)));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientTrack.clear());

		WorldRenderEvents.AFTER_ENTITIES.register(TrackRenderer::render);
		MarkerToolItem.openSettings = player -> Minecraft.getInstance().setScreen(new MarkerScreen());
	}
}

package msr3.railmod.client;

import msr3.railmod.client.gui.DepotScreen;
import msr3.railmod.client.gui.MarkerScreen;
import msr3.railmod.client.gui.ScheduleScreen;
import msr3.railmod.net.ScheduleStatePayload;
import msr3.railmod.client.render.CarRenderer;
import msr3.railmod.net.DepotStatePayload;
import msr3.railmod.net.DriveStatePayload;
import msr3.railmod.net.SignalPayload;
import msr3.railmod.RailMod;
import msr3.railmod.net.ReloadPayload;
import msr3.railmod.net.MarkerEditPayload;
import msr3.railmod.client.gui.MarkerEditScreen;
import msr3.railmod.net.HornPayload;
import msr3.railmod.client.audio.CarEffects;
import msr3.railmod.client.render.PackModels;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import msr3.railmod.vehicle.RailEntities;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import msr3.railmod.client.render.TrackRenderer;
import msr3.railmod.item.MarkerToolItem;
import msr3.railmod.item.TrackToolItem;
import msr3.railmod.client.gui.RailScreen;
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
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			ClientTrack.clear();
			DriveHud.update(DriveStatePayload.OFF);
		});

		WorldRenderEvents.BEFORE_ENTITIES.register(TrackRenderer::render);
		DriveControls.register();
		ClientPlayNetworking.registerGlobalReceiver(MarkerEditPayload.TYPE,
				(payload, context) -> Minecraft.getInstance().setScreen(new MarkerEditScreen(payload.marker())));
		TrackToolItem.chooseRail = player -> {
			if (ClientTrack.start() == null) {
				Minecraft.getInstance().setScreen(new RailScreen());
			}
		};
		CarEffects.register();
		ClientPlayNetworking.registerGlobalReceiver(HornPayload.TYPE,
				(payload, context) -> CarEffects.horn(payload.car()));
		ClientPlayNetworking.registerGlobalReceiver(ReloadPayload.TYPE, (payload, context) -> {
			RailMod.loadPacks();
			PackModels.clear();
			TrackRenderer.invalidate();
			TrackRenderer.reloadRails();
			CarEffects.clear();
		});
		HudRenderCallback.EVENT.register((graphics, tick) -> DriveHud.render(graphics));
		ClientPlayNetworking.registerGlobalReceiver(DriveStatePayload.TYPE,
				(payload, context) -> DriveHud.update(payload));
		ClientPlayNetworking.registerGlobalReceiver(SignalPayload.TYPE,
				(payload, context) -> ClientTrack.setAspects(payload.aspects()));
		EntityRendererRegistry.register(RailEntities.CAR, CarRenderer::new);
		ClientPlayNetworking.registerGlobalReceiver(ScheduleStatePayload.TYPE, (payload, context) -> {
			if (Minecraft.getInstance().screen instanceof ScheduleScreen screen) {
				screen.update(payload.state());
			} else if (payload.open()) {
				Minecraft.getInstance().setScreen(new ScheduleScreen(payload.state()));
			}
		});
		ClientPlayNetworking.registerGlobalReceiver(DepotStatePayload.TYPE, (payload, context) -> {
			if (Minecraft.getInstance().screen instanceof DepotScreen screen) {
				screen.update(payload.formations());
			} else if (payload.open()) {
				Minecraft.getInstance().setScreen(new DepotScreen(payload.formations()));
			}
		});
		MarkerToolItem.openSettings = (player, kind) -> Minecraft.getInstance().setScreen(new MarkerScreen(kind));
	}
}

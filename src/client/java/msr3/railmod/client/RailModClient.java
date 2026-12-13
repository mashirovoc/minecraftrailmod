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
import msr3.railmod.client.gui.ShopScreen;
import msr3.railmod.client.gui.LookScreen;
import msr3.railmod.client.audio.GateSounds;
import msr3.railmod.client.render.MachineRenderer;
import msr3.railmod.fare.GateSoundPayload;
import msr3.railmod.fare.LookPayload;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import msr3.railmod.fare.FareBlocks;
import msr3.railmod.fare.ShopPayload;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.minecraft.client.renderer.RenderType;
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
		ClientPlayNetworking.registerGlobalReceiver(ShopPayload.TYPE, (payload, context) -> {
			if (Minecraft.getInstance().screen instanceof ShopScreen screen) {
				screen.update(payload);
			} else if (payload.open()) {
				Minecraft.getInstance().setScreen(new ShopScreen(payload));
			}
		});
		BlockRenderLayerMap.INSTANCE.putBlock(FareBlocks.GATE, RenderType.cutout());
		BlockEntityRenderers.register(FareBlocks.ENTITY, MachineRenderer::new);
		ClientPlayNetworking.registerGlobalReceiver(msr3.railmod.signal.SignalBlockPayload.TYPE, (payload, context) -> {
			if (Minecraft.getInstance().screen instanceof msr3.railmod.client.gui.SignalBlockScreen screen) {
				screen.update(payload);
			} else if (payload.open()) {
				Minecraft.getInstance().setScreen(new msr3.railmod.client.gui.SignalBlockScreen(payload));
			}
		});
		BlockEntityRenderers.register(msr3.railmod.station.StationBlocks.ENTITY, msr3.railmod.client.render.StationRenderer::new);
		BlockRenderLayerMap.INSTANCE.putBlock(msr3.railmod.station.StationBlocks.PLATFORM_DOOR_PART, RenderType.cutout());
		ClientPlayNetworking.registerGlobalReceiver(msr3.railmod.station.DoorSoundPayload.TYPE,
				(payload, context) -> msr3.railmod.client.audio.GateSounds.door(payload));
		ClientPlayNetworking.registerGlobalReceiver(LookPayload.TYPE,
				(payload, context) -> Minecraft.getInstance().setScreen(new LookScreen(payload)));
		ClientPlayNetworking.registerGlobalReceiver(GateSoundPayload.TYPE,
				(payload, context) -> GateSounds.play(payload));
		ClientPlayNetworking.registerGlobalReceiver(MarkerEditPayload.TYPE,
				(payload, context) -> Minecraft.getInstance().setScreen(new MarkerEditScreen(payload.marker())));
		TrackToolItem.chooseRail = player -> {
			if (ClientTrack.start() == null) {
				Minecraft.getInstance().setScreen(new RailScreen());
			}
		};
		CarEffects.register();
		msr3.railmod.client.audio.SpeakerSounds.register();
		net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(msr3.railmod.sound.Speakers.ENTITY,
				msr3.railmod.client.render.SpeakerRenderer::new);
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(msr3.railmod.sound.SpeakerPayload.TYPE,
				(payload, context) -> context.client().setScreen(new msr3.railmod.client.gui.SpeakerScreen(payload)));
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(msr3.railmod.fare.PickPayload.TYPE,
				(payload, context) -> context.client().setScreen(new msr3.railmod.client.gui.PickScreen(payload)));
		msr3.railmod.client.ClientWalking.register();
		msr3.railmod.client.road.RoadClient.register();
		net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(msr3.railmod.lift.Lifts.CAR,
				msr3.railmod.client.lift.LiftCarRenderer::new);
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(msr3.railmod.lift.LiftPayload.TYPE,
				(payload, context) -> context.client().setScreen(new msr3.railmod.client.lift.ElevatorScreen(payload)));
		net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(msr3.railmod.lift.Lifts.RIDE,
				net.minecraft.client.renderer.entity.NoopRenderer::new);
		net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap.INSTANCE.putBlock(msr3.railmod.lift.Lifts.ESCALATOR,
				net.minecraft.client.renderer.RenderType.translucent());
		net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(msr3.railmod.people.People.PASSENGER,
				msr3.railmod.client.people.PassengerRenderer::new);
		msr3.railmod.client.audio.BusSounds.register();
		WorldRenderEvents.AFTER_ENTITIES.register(msr3.railmod.client.render.Headlights::render);
		ClientPlayNetworking.registerGlobalReceiver(HornPayload.TYPE,
				(payload, context) -> CarEffects.horn(payload.car()));
		ClientPlayNetworking.registerGlobalReceiver(ReloadPayload.TYPE, (payload, context) -> {
			RailMod.loadPacks();
			PackModels.clear();
			msr3.railmod.client.render.RoadModels.clear();
			msr3.railmod.client.audio.BusSounds.clear();
			TrackRenderer.invalidate();
			TrackRenderer.reloadRails();
			CarEffects.clear();
			MachineRenderer.clear();
			msr3.railmod.client.render.StationRenderer.clear();
		});
		HudRenderCallback.EVENT.register((graphics, tick) -> DriveHud.render(graphics));
		ClockHud.register();
		RideHud.register();
		ClientPlayNetworking.registerGlobalReceiver(msr3.railmod.net.RideInfoPayload.TYPE,
				(payload, context) -> RideHud.receive(payload));
		HudRenderCallback.EVENT.register((graphics, tick) -> RideHud.render(graphics));
		msr3.railmod.client.audio.SoundSpace.register();
		HudRenderCallback.EVENT.register((graphics, tick) -> ClockHud.render(graphics));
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
		msr3.railmod.build.StructureTool.openSettings = (player, tool) -> Minecraft.getInstance()
				.setScreen(new msr3.railmod.client.gui.StructureScreen(tool));
		ClientPlayNetworking.registerGlobalReceiver(msr3.railmod.build.StructuresPayload.TYPE, (payload, context) -> {
			if (payload.first()) {
				ClientTrack.STRUCTURES.clear();
				TrackRenderer.clearStructures();
			}
			ClientTrack.STRUCTURES.addAll(msr3.railmod.build.StructureNbt.read(payload.data(), "structures"));
		});
		msr3.railmod.build.PlatformTool.openSettings = player -> Minecraft.getInstance().setScreen(new msr3.railmod.client.gui.PlatformScreen());
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(msr3.railmod.build.PlatformsPayload.TYPE,
				(payload, context) -> {
					if (payload.first()) {
						ClientTrack.PLATFORMS.clear();
					}
					ClientTrack.PLATFORMS.addAll(msr3.railmod.build.PlatformNbt.read(payload.data(), "platforms"));
				});
		MarkerToolItem.openSettings = (player, kind) -> Minecraft.getInstance().setScreen(new MarkerScreen(kind));
	}
}

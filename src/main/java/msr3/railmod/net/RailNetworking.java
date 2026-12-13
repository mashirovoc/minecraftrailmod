package msr3.railmod.net;

import msr3.railmod.RailMod;
import msr3.railmod.item.MarkerEditItem;
import msr3.railmod.item.ToolSessions;
import msr3.railmod.sim.DepotService;
import msr3.railmod.sim.ScheduleEditor;
import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.TrackNetwork;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class RailNetworking {
	private static final int BATCH = 1000;

	private RailNetworking() {
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(ServerTimePayload.TYPE, ServerTimePayload.CODEC);
		PayloadTypeRegistry.playS2C().register(NetworkSyncPayload.TYPE, NetworkSyncPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(ToolStatePayload.TYPE, ToolStatePayload.CODEC);
		PayloadTypeRegistry.playC2S().register(MarkerSettingsPayload.TYPE, MarkerSettingsPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(DepotActionPayload.TYPE, DepotActionPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(DriveInputPayload.TYPE, DriveInputPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(DriveStatePayload.TYPE, DriveStatePayload.CODEC);
		PayloadTypeRegistry.playS2C().register(SignalPayload.TYPE, SignalPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(RideInfoPayload.TYPE, RideInfoPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(ReloadPayload.TYPE, ReloadPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(HornPayload.TYPE, HornPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(RailStylePayload.TYPE, RailStylePayload.CODEC);
		PayloadTypeRegistry.playS2C().register(MarkerEditPayload.TYPE, MarkerEditPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(MarkerChangePayload.TYPE, MarkerChangePayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(MarkerChangePayload.TYPE,
				(payload, context) -> MarkerEditItem.apply(context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(RailStylePayload.TYPE,
				(payload, context) -> ToolSessions.setRail(context.player(), payload.style()));
		ServerPlayNetworking.registerGlobalReceiver(DriveInputPayload.TYPE,
				(payload, context) -> TrainManager.input(context.player(), payload.action()));
		PayloadTypeRegistry.playS2C().register(ScheduleStatePayload.TYPE, ScheduleStatePayload.CODEC);
		PayloadTypeRegistry.playC2S().register(ScheduleEditPayload.TYPE, ScheduleEditPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(ScheduleEditPayload.TYPE,
				(payload, context) -> ScheduleEditor.handle(context.player(), payload.edit()));
		PayloadTypeRegistry.playS2C().register(DepotStatePayload.TYPE, DepotStatePayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(DepotActionPayload.TYPE,
				(payload, context) -> DepotService.handle(context.player(), payload));

		ServerPlayNetworking.registerGlobalReceiver(MarkerSettingsPayload.TYPE,
				(payload, context) -> ToolSessions.setMarker(context.player(), payload));

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			if (ServerPlayNetworking.canSend(handler, ServerTimePayload.TYPE)) {
				sender.sendPacket(new ServerTimePayload(System.currentTimeMillis(), RailMod.config().timezone));
				sync(handler.getPlayer());
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> ToolSessions.remove(handler.getPlayer()));
		ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, from, to) -> {
			ToolSessions.clearStart(player);
			sync(player);
		});
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> sync(newPlayer));
	}

	/** Sends the whole track of the player's dimension. Nearby-only sync comes with trains. */
	public static void sync(ServerPlayer player) {
		if (!ServerPlayNetworking.canSend(player, NetworkSyncPayload.TYPE)) {
			return;
		}
		TrackNetwork network = NetworkData.get(player.serverLevel()).network();
		var track = RailMod.config().track;
		platforms(player, network);
		structures(player, network);
		boolean first = true;
		for (var nodes : batches(network.nodes())) {
			ServerPlayNetworking.send(player, new NetworkSyncPayload(first, track.minRadius, track.maxGradePermille,
					track.gaugeMm, nodes, List.of(), List.of()));
			first = false;
		}
		for (var segments : batches(network.segments())) {
			ServerPlayNetworking.send(player, new NetworkSyncPayload(false, track.minRadius, track.maxGradePermille,
					track.gaugeMm, List.of(), segments, List.of()));
		}
		for (var markers : batches(network.markers())) {
			ServerPlayNetworking.send(player, new NetworkSyncPayload(false, track.minRadius, track.maxGradePermille,
					track.gaugeMm, List.of(), List.of(), markers));
		}
	}

	private static void platforms(ServerPlayer player, TrackNetwork network) {
		var all = new java.util.ArrayList<>(network.platforms().values());
		for (int i = 0; i == 0 || i < all.size(); i += 20) {
			var data = new net.minecraft.nbt.CompoundTag();
			data.put("platforms", msr3.railmod.build.PlatformNbt.write(all.subList(i, Math.min(all.size(), i + 20))));
			ServerPlayNetworking.send(player, new msr3.railmod.build.PlatformsPayload(i == 0, data));
		}
	}

	private static void structures(ServerPlayer player, TrackNetwork network) {
		var all = new java.util.ArrayList<>(network.structures().values());
		for (int i = 0; i == 0 || i < all.size(); i += 10) {
			var data = new net.minecraft.nbt.CompoundTag();
			data.put("structures", msr3.railmod.build.StructureNbt.write(all.subList(i, Math.min(all.size(), i + 10))));
			ServerPlayNetworking.send(player, new msr3.railmod.build.StructuresPayload(i == 0, data));
		}
	}

	public static void syncAll(ServerLevel level) {
		level.players().forEach(RailNetworking::sync);
	}

	/** At least one batch, so an empty network still resets the client. */
	private static <T> List<List<T>> batches(Collection<T> items) {
		List<T> all = new ArrayList<>(items);
		List<List<T>> result = new ArrayList<>();
		for (int i = 0; i == 0 || i < all.size(); i += BATCH) {
			result.add(all.subList(i, Math.min(all.size(), i + BATCH)));
		}
		return result;
	}
}

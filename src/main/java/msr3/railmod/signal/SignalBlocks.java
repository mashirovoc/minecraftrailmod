package msr3.railmod.signal;

import msr3.railmod.RailMod;
import msr3.railmod.fare.FareBlocks;
import msr3.railmod.permission.RailPermissions;
import msr3.railmod.track.Marker;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.SpotMarker;
import msr3.railmod.track.StationMarker;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The signal block and its screen's traffic with the server. */
public final class SignalBlocks {
	public static final Block BLOCK = FareBlocks.register("signal_block", SignalControlBlock::new);
	public static final BlockEntityType<SignalControlEntity> ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "signal_block"),
			FabricBlockEntityTypeBuilder.create(SignalControlEntity::new, BLOCK).build());

	/** Who has which block's screen open, to keep it up to date. */
	private static final Map<UUID, BlockPos> VIEWERS = new HashMap<>();

	private SignalBlocks() {
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(SignalBlockPayload.TYPE, SignalBlockPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(SignalBlockEditPayload.TYPE, SignalBlockEditPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(SignalBlockEditPayload.TYPE,
				(payload, context) -> edit(context.player(), payload));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> VIEWERS.remove(handler.getPlayer().getUUID()));
	}

	private static SignalControlEntity entity(ServerPlayer player, BlockPos pos) {
		var level = player.serverLevel();
		if (!level.isLoaded(pos) || player.distanceToSqr(pos.getCenter()) > 144
				|| !RailPermissions.can(player, RailPermissions.TRACK_EDIT)
				|| !(level.getBlockEntity(pos) instanceof SignalControlEntity entity)) {
			return null;
		}
		return entity;
	}

	public static void open(ServerPlayer player, BlockPos pos) {
		SignalControlEntity entity = entity(player, pos);
		if (entity != null) {
			VIEWERS.put(player.getUUID(), pos.immutable());
			entity.evaluate(player.serverLevel());
			ServerPlayNetworking.send(player, snapshot(player.serverLevel(), pos, entity, true));
		}
	}

	/** Sends the live readings to those who have this block's screen open. */
	static void pushToViewers(ServerLevel level, BlockPos pos, SignalControlEntity entity) {
		for (var viewer : new HashSet<>(VIEWERS.entrySet())) {
			if (!viewer.getValue().equals(pos)) {
				continue;
			}
			ServerPlayer player = level.getServer().getPlayerList().getPlayer(viewer.getKey());
			if (player == null || player.serverLevel() != level || player.distanceToSqr(pos.getCenter()) > 400) {
				VIEWERS.remove(viewer.getKey());
			} else {
				ServerPlayNetworking.send(player, snapshot(level, pos, entity, false));
			}
		}
	}

	private static SignalBlockPayload snapshot(ServerLevel level, BlockPos pos, SignalControlEntity entity, boolean open) {
		var network = NetworkData.get(level).network();
		List<SignalBlockPayload.LinkInfo> links = new ArrayList<>();
		for (var link : entity.links()) {
			int kind = 4;
			String label = "?";
			if (link.head() != null) {
				kind = 3;
				label = "信号機 " + link.head().toShortString();
			} else {
				Marker marker = network.marker(link.marker());
				if (marker instanceof SpotMarker m) {
					kind = 0;
					label = "スポット " + m.name();
				} else if (marker instanceof StationMarker m) {
					kind = 1;
					label = (m.stabling() ? "留置 " : "駅 ") + m.station() + " " + m.platform();
				} else if (marker instanceof SignalMarker) {
					kind = 2;
					label = "信号";
				}
			}
			var reading = entity.readings().get(link.alias());
			links.add(new SignalBlockPayload.LinkInfo(link.alias(), kind, label, reading == null ? "" : reading.describe()));
		}
		List<SignalBlockPayload.RuleInfo> rules = new ArrayList<>();
		for (int i = 0; i < entity.rules().size(); i++) {
			var rule = entity.rules().get(i);
			rules.add(new SignalBlockPayload.RuleInfo(rule.expr(), rule.cap(), rule.power(),
					i < entity.errors().size() ? entity.errors().get(i) : ""));
		}
		return new SignalBlockPayload(pos, open, links, rules, entity.power());
	}

	private static void edit(ServerPlayer player, SignalBlockEditPayload edit) {
		SignalControlEntity entity = entity(player, edit.pos());
		if (entity == null) {
			return;
		}
		var old = new ArrayList<>(entity.links());
		List<SignalControlEntity.Link> links = new ArrayList<>();
		for (int i = 0; i < old.size() && i < edit.aliases().size(); i++) {
			String alias = edit.aliases().get(i).strip();
			if (!alias.isEmpty()) {
				var link = new SignalControlEntity.Link(alias, old.get(i).marker(), old.get(i).head());
				// a bad or doubled name keeps the old one
				links.add(link.valid() && links.stream().noneMatch(l -> l.alias().equals(alias)) ? link : old.get(i));
			}
		}
		entity.replace(links, edit.rules());
		entity.evaluate(player.serverLevel());
		ServerPlayNetworking.send(player, snapshot(player.serverLevel(), edit.pos(), entity, false));
	}
}

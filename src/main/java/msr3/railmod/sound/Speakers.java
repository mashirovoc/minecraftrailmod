package msr3.railmod.sound;

import msr3.railmod.RailMod;
import msr3.railmod.fare.FareBlocks;
import msr3.railmod.permission.RailPermissions;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.StationMarker;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The speaker block, its settings screen and what it sends to be played. */
public final class Speakers {
	public static final Block SPEAKER = FareBlocks.register("speaker", SpeakerBlock::new);
	public static final BlockEntityType<SpeakerEntity> ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "speaker"),
			FabricBlockEntityTypeBuilder.create(SpeakerEntity::new, SPEAKER).build());

	/** How far off a platform may be and still be offered. */
	private static final double NEARBY = 500;

	private Speakers() {
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(SpeakerPayload.TYPE, SpeakerPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(SpeakerPayload.TYPE, SpeakerPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(PlaySoundsPayload.TYPE, PlaySoundsPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(SpeakerPayload.TYPE,
				(payload, context) -> save(context.player(), payload));
	}

	static void open(ServerPlayer player, BlockPos pos) {
		var level = player.serverLevel();
		if (!RailPermissions.can(player, RailPermissions.TRACK_EDIT)
				|| !(level.getBlockEntity(pos) instanceof SpeakerEntity speaker)) {
			return;
		}
		CompoundTag data = speaker.config().copy();
		// one entry per platform: a platform may have several stop markers
		ListTag platforms = new ListTag();
		List<String> seen = new ArrayList<>();
		var from = new msr3.railmod.track.Vec(pos.getX(), pos.getY(), pos.getZ());
		UUID tied = data.hasUUID("link") ? data.getUUID("link") : null;
		NetworkData.get(level).network().markers().stream()
				.filter(StationMarker.class::isInstance).map(StationMarker.class::cast).filter(s -> !s.stabling())
				.filter(s -> s.id().equals(tied) || NetworkData.get(level).network().curve(s.segment()).position(s.s())
						.distance(from) <= NEARBY)
				.sorted(java.util.Comparator.comparingDouble(s -> NetworkData.get(level).network().curve(s.segment())
						.position(s.s()).distance(new msr3.railmod.track.Vec(pos.getX(), pos.getY(), pos.getZ()))))
				.forEach(s -> {
					String label = s.station() + " " + s.platform() + "番線";
					if (!seen.contains(label) && seen.size() < 200) {
						seen.add(label);
						CompoundTag t = new CompoundTag();
						t.putUUID("id", s.id());
						t.putString("label", label);
						platforms.add(t);
					}
				});
		data.put("platforms", platforms);
		ServerPlayNetworking.send(player, new SpeakerPayload(pos, data));
	}

	private static void save(ServerPlayer player, SpeakerPayload payload) {
		var level = player.serverLevel();
		BlockPos pos = payload.pos();
		if (payload.data() == null || !level.isLoaded(pos) || player.distanceToSqr(pos.getCenter()) > 144
				|| !RailPermissions.can(player, RailPermissions.TRACK_EDIT)
				|| !(level.getBlockEntity(pos) instanceof SpeakerEntity speaker)) {
			return;
		}
		CompoundTag in = payload.data();
		CompoundTag out = new CompoundTag();
		for (String event : SpeakerEntity.EVENTS) {
			ListTag list = in.getList(event, Tag.TAG_STRING);
			List<String> sounds = new ArrayList<>();
			for (int i = 0; i < list.size() && sounds.size() < SpeakerEntity.MAX_SOUNDS; i++) {
				if (list.getString(i).length() <= 64) {
					sounds.add(list.getString(i));
				}
			}
			out.put(event, SpeakerEntity.list(sounds));
		}
		for (String event : SpeakerEntity.TIMED) {
			out.putInt(event + "Sec", Math.max(0, Math.min(SpeakerEntity.MAX_LEAD, in.getInt(event + "Sec"))));
		}
		out.putInt("volume", Math.max(0, Math.min(100, in.getInt("volume"))));
		out.putInt("range", SpeakerEntity.range(in));
		int every = in.getInt("every");
		out.putInt("every", every <= 0 ? 0 : Math.max(20, Math.min(3600, every)));
		if (in.hasUUID("link")) {
			UUID link = in.getUUID("link");
			if (NetworkData.get(level).network().marker(link) instanceof StationMarker) {
				out.putUUID("link", link);
			}
		}
		String model = in.getString("model");
		out.putString("model", RtmPacks.machines().containsKey(model) ? model : "");
		speaker.setConfig(out);
	}
}

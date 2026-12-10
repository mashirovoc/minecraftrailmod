package msr3.railmod.road;

import msr3.railmod.RailMod;
import msr3.railmod.track.NetworkNbt;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The roads of one dimension, kept apart from the railway. A road is a one-way line: traffic runs the way it
 * was drawn (from a segment's a end to its b end).
 */
public final class RoadData extends SavedData {
	private static final SavedData.Factory<RoadData> FACTORY = new SavedData.Factory<>(RoadData::new, RoadData::load, null);

	private final TrackNetwork lines = new TrackNetwork();
	private final Map<UUID, RoadMarker> markers = new LinkedHashMap<>();

	public TrackNetwork lines() {
		return lines;
	}

	public Map<UUID, RoadMarker> markers() {
		return markers;
	}

	public static RoadData get(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(FACTORY, RailMod.MOD_ID + "_roads");
	}

	private static RoadData load(CompoundTag tag, HolderLookup.Provider registries) {
		RoadData data = new RoadData();
		read(tag, data.lines, data.markers);
		return data;
	}

	public static void read(CompoundTag tag, TrackNetwork lines, Map<UUID, RoadMarker> markers) {
		NetworkNbt.read(tag, lines, new LinkedHashMap<>());
		for (Tag entry : tag.getList("roadMarkers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			RoadMarker marker = new RoadMarker(t.getUUID("id"), RoadMarker.Kind.valueOf(t.getString("kind")),
					new Vec(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")), t.getInt("interval"));
			markers.put(marker.id(), marker);
		}
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		NetworkNbt.write(tag, lines, new LinkedHashMap<>());
		ListTag list = new ListTag();
		for (RoadMarker marker : markers.values()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", marker.id());
			t.putString("kind", marker.kind().name());
			t.putDouble("x", marker.position().x());
			t.putDouble("y", marker.position().y());
			t.putDouble("z", marker.position().z());
			t.putInt("interval", marker.interval());
			list.add(t);
		}
		tag.put("roadMarkers", list);
		return tag;
	}
}

package msr3.railmod.lift;

import msr3.railmod.RailMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;

/** The lifts of one dimension: floor names, which floor each call button serves, and where each cab stands. */
public final class LiftData extends SavedData {
	private static final SavedData.Factory<LiftData> FACTORY = new SavedData.Factory<>(LiftData::new, LiftData::load, null);

	/** Floor block position to the name given to it. */
	final Map<Long, String> names = new HashMap<>();
	/** Button position to the floor block it calls the cab to. */
	final Map<Long, Long> buttons = new HashMap<>();
	/** Column (a position at height 0) to the height of the floor block the cab stands on. */
	final Map<Long, Integer> parked = new HashMap<>();

	static LiftData get(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(FACTORY, RailMod.MOD_ID + "_lifts");
	}

	private static LiftData load(CompoundTag tag, HolderLookup.Provider registries) {
		LiftData data = new LiftData();
		CompoundTag names = tag.getCompound("names");
		names.getAllKeys().forEach(k -> data.names.put(Long.parseLong(k), names.getString(k)));
		CompoundTag buttons = tag.getCompound("buttons");
		buttons.getAllKeys().forEach(k -> data.buttons.put(Long.parseLong(k), buttons.getLong(k)));
		CompoundTag parked = tag.getCompound("parked");
		parked.getAllKeys().forEach(k -> data.parked.put(Long.parseLong(k), parked.getInt(k)));
		return data;
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		CompoundTag n = new CompoundTag();
		names.forEach((k, v) -> n.putString(Long.toString(k), v));
		CompoundTag b = new CompoundTag();
		buttons.forEach((k, v) -> b.putLong(Long.toString(k), v));
		CompoundTag p = new CompoundTag();
		parked.forEach((k, v) -> p.putInt(Long.toString(k), v));
		tag.put("names", n);
		tag.put("buttons", b);
		tag.put("parked", p);
		return tag;
	}
}

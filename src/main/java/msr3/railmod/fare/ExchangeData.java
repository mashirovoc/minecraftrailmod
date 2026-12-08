package msr3.railmod.fare;

import msr3.railmod.RailMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.Map;

/** What the exchange machines buy and for how much, one list for the whole world. */
public final class ExchangeData extends SavedData {
	public static final int MAX_OFFERS = 60;
	public static final int MAX_PRICE = 1_000_000;
	private static final String NAME = RailMod.MOD_ID + "_exchange";
	private static final SavedData.Factory<ExchangeData> FACTORY =
			new SavedData.Factory<>(ExchangeData::new, ExchangeData::load, null);

	private final Map<String, Integer> offers = new LinkedHashMap<>();

	/** Item id to yen per piece. */
	public Map<String, Integer> offers() {
		return offers;
	}

	public static ExchangeData get(MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
	}

	private static ExchangeData load(CompoundTag tag, HolderLookup.Provider registries) {
		ExchangeData data = new ExchangeData();
		for (Tag entry : tag.getList("offers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			data.offers.put(t.getString("item"), t.getInt("price"));
		}
		return data;
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		ListTag list = new ListTag();
		offers.forEach((item, price) -> {
			CompoundTag t = new CompoundTag();
			t.putString("item", item);
			t.putInt("price", price);
			list.add(t);
		});
		tag.put("offers", list);
		return tag;
	}
}

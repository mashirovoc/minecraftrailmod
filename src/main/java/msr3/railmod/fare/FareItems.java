package msr3.railmod.fare;

import msr3.railmod.RailMod;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Money, tickets and IC cards. */
public final class FareItems {
	public static final DataComponentType<Pass> PASS = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "pass"),
			DataComponentType.<Pass>builder().persistent(Pass.CODEC)
					.networkSynchronized(ByteBufCodecs.fromCodecWithRegistries(Pass.CODEC)).build());

	/** In the order of Cash.VALUES. */
	public static final List<Item> MONEY = new ArrayList<>();
	public static final Item TICKET = register("ticket", p -> new PassItem(p.stacksTo(1), false));
	public static final Item IC_CARD = register("ic_card", p -> new PassItem(p.stacksTo(1), true));

	static {
		for (int value : Cash.VALUES) {
			MONEY.add(register("yen_" + value, Item::new));
		}
	}

	private FareItems() {
	}

	/** Loading this class registers everything; it must happen while the mod starts. */
	public static void register() {
	}

	private static Item register(String name, Function<Item.Properties, Item> factory) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM,
				ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, name));
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
	}
}

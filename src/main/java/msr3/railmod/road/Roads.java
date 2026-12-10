package msr3.railmod.road;

import msr3.railmod.RailMod;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.function.Function;

/** The road side of the mod: its tools, its vehicle and its creative tab. */
public final class Roads {
	private static final ResourceKey<EntityType<?>> CAR_KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "road_car"));
	public static final EntityType<RoadCarEntity> CAR = Registry.register(BuiltInRegistries.ENTITY_TYPE, CAR_KEY,
			EntityType.Builder.<RoadCarEntity>of(RoadCarEntity::new, MobCategory.MISC)
					.sized(1.8f, 1.6f).noSummon().noSave().clientTrackingRange(12).updateInterval(1).build(CAR_KEY));

	public static final Item ROAD_TOOL = item("road_tool", RoadToolItem::new);
	public static final Item FLOOR_TOOL = item("road_floor_tool", RoadFloorItem::new);
	public static final Item SPAWN_MARKER = item("road_spawn_marker", p -> new RoadMarkerItem(p, RoadMarker.Kind.SPAWN));
	public static final Item DESPAWN_MARKER = item("road_despawn_marker", p -> new RoadMarkerItem(p, RoadMarker.Kind.DESPAWN));

	private Roads() {
	}

	private static Item item(String name, Function<Item.Properties, Item> factory) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM,
				ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, name));
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key).stacksTo(1)));
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(RoadSyncPayload.TYPE, RoadSyncPayload.CODEC);
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB,
				ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "roads"),
				FabricItemGroup.builder().title(Component.translatable("itemGroup.msr3railmod.roads"))
						.icon(() -> new ItemStack(ROAD_TOOL)).displayItems((parameters, output) -> {
							output.accept(ROAD_TOOL);
							output.accept(FLOOR_TOOL);
							output.accept(SPAWN_MARKER);
							output.accept(DESPAWN_MARKER);
						}).build());
		RoadTraffic.register();
	}
}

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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** The road side of the mod: its tools, its vehicles and its creative tab. */
public final class Roads {
	private static final ResourceKey<EntityType<?>> CAR_KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "road_car"));
	public static final EntityType<RoadCarEntity> CAR = Registry.register(BuiltInRegistries.ENTITY_TYPE, CAR_KEY,
			EntityType.Builder.<RoadCarEntity>of(RoadCarEntity::new, MobCategory.MISC)
					.sized(1.8f, 1.6f).noSummon().clientTrackingRange(12).updateInterval(1).build(CAR_KEY));

	private static final List<Item> ITEMS = new ArrayList<>();
	public static final Item ROAD_TOOL = item("road_tool", RoadToolItem::new);
	public static final Item FLOOR_TOOL = item("road_floor_tool", RoadFloorItem::new);
	public static final Item SPAWN_MARKER = marker("road_spawn_marker", RoadMarker.Kind.SPAWN, 1, 5, 10, 20, 60);
	public static final Item DESPAWN_MARKER = marker("road_despawn_marker", RoadMarker.Kind.DESPAWN, 0);
	public static final Item SPEED_MARKER = marker("road_speed_marker", RoadMarker.Kind.SPEED, 1, 20, 30, 40, 50, 60);
	public static final Item STOP_MARKER = marker("road_stop_marker", RoadMarker.Kind.STOP, 0);
	public static final Item PRIORITY_MARKER = marker("road_priority_marker", RoadMarker.Kind.PRIORITY, 0);
	public static final Item SIGNAL_MARKER = marker("road_signal_marker", RoadMarker.Kind.SIGNAL, 0, 0, 1);
	public static final Item CROSSWALK_MARKER = marker("road_crosswalk_marker", RoadMarker.Kind.CROSSWALK, 0);
	public static final Item CROSSING_MARKER = marker("road_crossing_marker", RoadMarker.Kind.CROSSING, 0);
	public static final Item BUS_STOP_MARKER = marker("bus_stop_marker", RoadMarker.Kind.BUS_STOP, 0);
	public static final Item BUS_ROUTE_TOOL = item("bus_route_tool", BusRouteItem::new);
	public static final Item BUS_KEY = item("bus_key", BusKeyItem::new);
	public static final Item BUS_DEPOT_MARKER = marker("bus_depot_marker", RoadMarker.Kind.BUS_DEPOT, 0);
	public static final Item CROSSING_STOP_MARKER = marker("road_crossing_stop_marker", RoadMarker.Kind.CROSSING_STOP, 0);
	public static final Item BUS_TOOL = item("bus_tool", BusToolItem::new);

	private Roads() {
	}

	private static Item marker(String name, RoadMarker.Kind kind, int first, int... values) {
		return item(name, p -> new RoadMarkerItem(p, kind, first, values));
	}

	private static Item item(String name, Function<Item.Properties, Item> factory) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM,
				ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, name));
		Item item = Registry.register(BuiltInRegistries.ITEM, key,
				factory.apply(new Item.Properties().setId(key).stacksTo(1)));
		ITEMS.add(item);
		return item;
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(RoadSyncPayload.TYPE, RoadSyncPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(RoadStatePayload.TYPE, RoadStatePayload.CODEC);
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB,
				ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "roads"),
				FabricItemGroup.builder().title(Component.translatable("itemGroup.msr3railmod.roads"))
						.icon(() -> new ItemStack(ROAD_TOOL))
						.displayItems((parameters, output) -> ITEMS.forEach(output::accept)).build());
		PayloadTypeRegistry.playS2C().register(BusScreenPayload.TYPE, BusScreenPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(BusActionPayload.TYPE, BusActionPayload.CODEC);
		net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(BusActionPayload.TYPE,
				(payload, context) -> BusEditor.handle(context.player(), payload.data()));
		PayloadTypeRegistry.playC2S().register(StopRequestPayload.TYPE, StopRequestPayload.CODEC);
		net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(StopRequestPayload.TYPE,
				(payload, context) -> {
					if (context.player().getVehicle() instanceof RoadCarEntity bus && bus.bus() && bus.requestStop()) {
						var pressed = Component.translatable("msr3railmod.road.stop_requested");
						bus.getPassengers().forEach(p -> {
							if (p instanceof net.minecraft.server.level.ServerPlayer rider) {
								rider.displayClientMessage(pressed, true);
							}
						});
						bus.level().playSound(null, bus.getX(), bus.getY() + 1.5, bus.getZ(),
								net.minecraft.sounds.SoundEvents.NOTE_BLOCK_CHIME.value(),
								net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 1.2f);
					}
				});
		RoadTraffic.register();
	}
}

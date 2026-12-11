package msr3.railmod.item;

import msr3.railmod.RailMod;
import msr3.railmod.net.MarkerSettingsPayload;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.function.Function;

public final class RailItems {
	public static final Item TRACK_TOOL = register("track_tool", TrackToolItem::new);
	public static final Item EDIT_TOOL = register("edit_tool", EditToolItem::new);
	public static final Item SPEED_MARKER = marker("speed_marker", MarkerSettingsPayload.Kind.SPEED);
	public static final Item STATION_MARKER = marker("station_marker", MarkerSettingsPayload.Kind.STATION);
	public static final Item STABLING_MARKER = marker("stabling_marker", MarkerSettingsPayload.Kind.STABLING);
	public static final Item DEPOT_MARKER = marker("depot_marker", MarkerSettingsPayload.Kind.DEPOT);
	public static final Item SIGNAL_MARKER = marker("signal_marker", MarkerSettingsPayload.Kind.SIGNAL);
	public static final Item SPOT_MARKER = marker("spot_marker", MarkerSettingsPayload.Kind.SPOT);
	public static final Item DIRECTION_MARKER = marker("direction_marker", MarkerSettingsPayload.Kind.DIRECTION);
	public static final Item MASTER_KEY = register("master_key", MasterKeyItem::new);
	public static final Item SIGNAL_LINK = register("signal_link", SignalLinkItem::new);
	public static final Item MARKER_EDIT_TOOL = register("marker_edit_tool", MarkerEditItem::new);
	public static final Item DEPOT_TOOL = register("depot_tool", DepotToolItem::new);
	public static final Item SCHEDULE_TOOL = register("schedule_tool", ScheduleToolItem::new);

	private RailItems() {
	}

	private static Item marker(String name, MarkerSettingsPayload.Kind kind) {
		return register(name, properties -> new MarkerToolItem(properties, kind));
	}

	private static Item register(String name, Function<Item.Properties, Item> factory) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM,
				ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, name));
		return Registry.register(BuiltInRegistries.ITEM, key,
				factory.apply(new Item.Properties().setId(key).stacksTo(1)));
	}

	/** The mod's own creative inventory tab. */
	public static void register() {
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB,
				ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "main"),
				FabricItemGroup.builder()
						.title(Component.translatable("itemGroup.msr3railmod"))
						.icon(() -> new ItemStack(TRACK_TOOL))
						.displayItems((parameters, output) -> {
							output.accept(TRACK_TOOL);
							output.accept(EDIT_TOOL);
							output.accept(SPEED_MARKER);
							output.accept(STATION_MARKER);
							output.accept(STABLING_MARKER);
							output.accept(DEPOT_MARKER);
							output.accept(SIGNAL_MARKER);
							output.accept(SPOT_MARKER);
							output.accept(DIRECTION_MARKER);
							output.accept(MARKER_EDIT_TOOL);
							output.accept(msr3.railmod.signal.SignalBlocks.BLOCK);
							output.accept(SIGNAL_LINK);
							output.accept(msr3.railmod.station.StationBlocks.SIGNAL_HEAD);
							output.accept(msr3.railmod.sound.Speakers.SPEAKER);
							output.accept(msr3.railmod.build.Building.PLATFORM);
							output.accept(msr3.railmod.build.Building.LAMP);
							output.accept(msr3.railmod.build.Building.TOOL);
							output.accept(msr3.railmod.build.Building.TUNNEL_TOOL);
							output.accept(msr3.railmod.build.Building.BED_TOOL);
							output.accept(msr3.railmod.build.Building.WIRE_TOOL);
							output.accept(msr3.railmod.build.Building.ERASER);
							output.accept(msr3.railmod.lift.Lifts.ESCALATOR);
							output.accept(msr3.railmod.lift.Lifts.ELEVATOR);
							output.accept(msr3.railmod.lift.Lifts.BUTTON);
							output.accept(msr3.railmod.people.People.WALK_TOOL);
							output.accept(msr3.railmod.people.People.ENTRANCE_MARKER);
							output.accept(msr3.railmod.people.People.WAIT_MARKER);
							output.accept(msr3.railmod.station.StationBlocks.SIGN_A);
							output.accept(msr3.railmod.station.StationBlocks.SIGN_B);
							output.accept(msr3.railmod.station.StationBlocks.ROUTE_MAP);
							output.accept(msr3.railmod.station.StationBlocks.LINE_SIGN);
							output.accept(msr3.railmod.station.StationBlocks.WAY_SIGN);
							output.accept(msr3.railmod.station.StationBlocks.BOARD_A);
							output.accept(msr3.railmod.station.StationBlocks.BOARD_B);
							output.accept(msr3.railmod.station.StationBlocks.PLATFORM_DOOR);
							output.accept(msr3.railmod.fare.FareBlocks.GATE);
							output.accept(msr3.railmod.fare.FareBlocks.VENDING);
							output.accept(msr3.railmod.fare.FareBlocks.EXCHANGE);
							output.accept(msr3.railmod.fare.FareItems.IC_CARD);
							msr3.railmod.fare.FareItems.MONEY.forEach(output::accept);
							output.accept(DEPOT_TOOL);
							output.accept(MASTER_KEY);
							output.accept(SCHEDULE_TOOL);
						})
						.build());
	}
}

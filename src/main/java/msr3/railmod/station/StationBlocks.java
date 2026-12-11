package msr3.railmod.station;

import msr3.railmod.RailMod;
import msr3.railmod.fare.FareBlocks;
import msr3.railmod.fare.MachineEntity;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.function.Function;

/** Name signs, departure boards, platform doors and signals. Placed and changed by builders only. */
public final class StationBlocks {
	public static final Block SIGN_A = block("station_sign_a", StationBlock.Type.SIGN_A);
	public static final Block SIGN_B = block("station_sign_b", StationBlock.Type.SIGN_B);
	public static final Block BOARD_A = block("departure_board_a", StationBlock.Type.BOARD_A);
	public static final Block BOARD_B = block("departure_board_b", StationBlock.Type.BOARD_B);
	public static final Block PLATFORM_DOOR = block("platform_door", StationBlock.Type.DOOR);
	public static final Block SIGNAL_HEAD = block("signal_head", StationBlock.Type.SIGNAL);
	public static final Block ROUTE_MAP = block("route_map", StationBlock.Type.ROUTE_MAP);
	public static final Block LINE_SIGN = block("line_sign", StationBlock.Type.LINE_SIGN);
	public static final Block WAY_SIGN = block("way_sign", StationBlock.Type.WAY_SIGN);
	/** No item: placed and removed together with its door. */
	public static final Block PLATFORM_DOOR_PART = Registry.register(BuiltInRegistries.BLOCK,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "platform_door_part"),
			new DoorPartBlock(BlockBehaviour.Properties.of()
					.setId(ResourceKey.create(Registries.BLOCK,
							ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "platform_door_part")))
					.strength(2, 3600000).noOcclusion().noLootTable()));

	public static final BlockEntityType<MachineEntity> ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "station"),
			FabricBlockEntityTypeBuilder.create((pos, state) -> new MachineEntity(StationBlocks.ENTITY, pos, state),
					SIGN_A, SIGN_B, BOARD_A, BOARD_B, PLATFORM_DOOR, SIGNAL_HEAD, ROUTE_MAP, LINE_SIGN, WAY_SIGN).build());

	private StationBlocks() {
	}

	private static Block block(String name, StationBlock.Type type) {
		return FareBlocks.register(name, p -> new StationBlock(type, p));
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(DoorSoundPayload.TYPE, DoorSoundPayload.CODEC);
	}
}

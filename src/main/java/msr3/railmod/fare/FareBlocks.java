package msr3.railmod.fare;

import msr3.railmod.RailMod;
import msr3.railmod.permission.RailPermissions;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.function.Function;

/**
 * Gate and machines. Only builders may place or break them: a rider who could set up a
 * gate of their own could choose their own fare.
 */
public final class FareBlocks {
	public static final Block GATE = register("ticket_gate", GateBlock::new);
	public static final Block VENDING = register("ticket_machine", p -> new MachineBlock(false, p));
	public static final Block EXCHANGE = register("exchange_machine", p -> new MachineBlock(true, p));
	public static final BlockEntityType<MachineEntity> ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "machine"),
			FabricBlockEntityTypeBuilder.create(MachineEntity::new, GATE, VENDING, EXCHANGE).build());

	private FareBlocks() {
	}

	public static final class FareBlockItem extends BlockItem {
		FareBlockItem(Block block, Properties properties) {
			super(block, properties);
		}

		@Override
		public InteractionResult place(BlockPlaceContext context) {
			if (context.getPlayer() instanceof ServerPlayer player
					&& !RailPermissions.can(player, RailPermissions.TRACK_EDIT)) {
				player.displayClientMessage(Component.translatable("msr3railmod.tool.no_permission"), true);
				return InteractionResult.FAIL;
			}
			return super.place(context);
		}
	}

	public static Block register(String name, Function<BlockBehaviour.Properties, Block> factory) {
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, name);
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id);
		Block block = Registry.register(BuiltInRegistries.BLOCK, key,
				factory.apply(BlockBehaviour.Properties.of().setId(key).strength(2, 3600000).noOcclusion()));
		ResourceKey<Item> item = ResourceKey.create(Registries.ITEM, id);
		Registry.register(BuiltInRegistries.ITEM, item,
				new FareBlockItem(block, new Item.Properties().setId(item).useBlockDescriptionPrefix()));
		return block;
	}

	public static void register() {
		Looks.register();
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
			boolean ours = state.is(GATE) || state.is(VENDING) || state.is(EXCHANGE)
					|| state.getBlock() instanceof BuilderBlock;
			return !ours || !(player instanceof ServerPlayer serverPlayer)
					|| RailPermissions.can(serverPlayer, RailPermissions.TRACK_EDIT);
		});
	}
}

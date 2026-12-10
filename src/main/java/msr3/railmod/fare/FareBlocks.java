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
			// read before placing: that uses up the item
			String model = chosenModel(context.getItemInHand());
			var pos = context.getClickedPos();
			InteractionResult result = super.place(context);
			if (result.consumesAction() && context.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
				Looks.wear(level, pos, model);
			}
			return result;
		}

		/** Sneak and use opens the model list instead of placing. */
		@Override
		public InteractionResult useOn(net.minecraft.world.item.context.UseOnContext context) {
			var player = context.getPlayer();
			if (player != null && player.isShiftKeyDown() && Looks.kindOf(getBlock().defaultBlockState()) >= 0) {
				list(player, context.getItemInHand());
				return InteractionResult.SUCCESS;
			}
			return super.useOn(context);
		}

		@Override
		public InteractionResult use(net.minecraft.world.level.Level level, net.minecraft.world.entity.player.Player player,
				net.minecraft.world.InteractionHand hand) {
			if (player.isShiftKeyDown() && Looks.kindOf(getBlock().defaultBlockState()) >= 0) {
				list(player, player.getItemInHand(hand));
				return InteractionResult.SUCCESS;
			}
			return super.use(level, player, hand);
		}

		private static String chosenModel(net.minecraft.world.item.ItemStack stack) {
			return stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
					net.minecraft.world.item.component.CustomData.EMPTY).copyTag().getString("look");
		}

		private void list(net.minecraft.world.entity.player.Player player, net.minecraft.world.item.ItemStack stack) {
			if (player instanceof ServerPlayer server && RailPermissions.can(server, RailPermissions.TRACK_EDIT)) {
				int kind = Looks.kindOf(getBlock().defaultBlockState());
				String now = chosenModel(stack);
				// signs and boards have two designs instead of models: say which this one is
				String id = BuiltInRegistries.BLOCK.getKey(getBlock()).getPath();
				if (kind == LookPayload.SIGN || kind == LookPayload.BOARD) {
					now = "design:" + id.substring(id.length() - 1);
				}
				net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(server, new PickPayload(kind, now));
			}
		}

		/** The player's choice from the list, kept on the item in hand. */
		static void chosen(ServerPlayer player, String choice) {
			for (var hand : net.minecraft.world.InteractionHand.values()) {
				var stack = player.getItemInHand(hand);
				if (!(stack.getItem() instanceof FareBlockItem item) || !RailPermissions.can(player, RailPermissions.TRACK_EDIT)) {
					continue;
				}
				int kind = Looks.kindOf(item.getBlock().defaultBlockState());
				if (choice.equals("design:a") || choice.equals("design:b")) {
					String id = BuiltInRegistries.BLOCK.getKey(item.getBlock()).getPath();
					if (kind == LookPayload.SIGN || kind == LookPayload.BOARD) {
						var other = BuiltInRegistries.ITEM.getValue(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID,
								id.substring(0, id.length() - 1) + choice.charAt(choice.length() - 1)));
						player.setItemInHand(hand, new net.minecraft.world.item.ItemStack(other, stack.getCount()));
					}
				} else if (Looks.fits(kind, choice)) {
					net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
							stack, tag -> tag.putString("look", choice));
				}
				return;
			}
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

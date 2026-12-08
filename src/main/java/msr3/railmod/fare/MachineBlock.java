package msr3.railmod.fare;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;

/** The ticket vending machine and the item exchange machine. */
public final class MachineBlock extends Block implements EntityBlock {
	public static final MapCodec<MachineBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Codec.BOOL.fieldOf("exchange").forGetter(MachineBlock::exchange),
			propertiesCodec()).apply(i, MachineBlock::new));

	private final boolean exchange;

	public MachineBlock(boolean exchange, Properties properties) {
		super(properties);
		this.exchange = exchange;
		registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
				.setValue(Looks.CUSTOM, false));
	}

	public boolean exchange() {
		return exchange;
	}

	@Override
	protected MapCodec<MachineBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(BlockStateProperties.HORIZONTAL_FACING, Looks.CUSTOM);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,
				context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
			BlockHitResult hit) {
		if (player instanceof ServerPlayer serverPlayer
				&& !(player.isShiftKeyDown() && Looks.open(serverPlayer, pos, state))) {
			Shop.send(serverPlayer, pos, true);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new MachineEntity(pos, state);
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return state.getValue(Looks.CUSTOM) ? RenderShape.INVISIBLE : RenderShape.MODEL;
	}
}

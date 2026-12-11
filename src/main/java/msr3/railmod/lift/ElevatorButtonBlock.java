package msr3.railmod.lift;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The button on a wall by a lift: calls the cab to the floor it is tied to. Lit while the cab is on its way. */
public final class ElevatorButtonBlock extends HorizontalDirectionalBlock {
	public static final MapCodec<ElevatorButtonBlock> CODEC = simpleCodec(ElevatorButtonBlock::new);
	public static final BooleanProperty LIT = BlockStateProperties.LIT;

	public ElevatorButtonBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIT, false));
	}

	@Override
	protected MapCodec<ElevatorButtonBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, LIT);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		// on the wall behind it
		return switch (state.getValue(FACING)) {
			case NORTH -> Block.box(5, 5, 14, 11, 13, 16);
			case SOUTH -> Block.box(5, 5, 0, 11, 13, 2);
			case WEST -> Block.box(14, 5, 5, 16, 13, 11);
			default -> Block.box(0, 5, 5, 2, 13, 11);
		};
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return Shapes.empty();
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
		if (level instanceof ServerLevel server && placer instanceof ServerPlayer player) {
			Lifts.placed(server, pos, player);
		}
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (player instanceof ServerPlayer server) {
			Lifts.press(server, pos);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
		if (!state.is(newState.getBlock()) && level instanceof ServerLevel server) {
			LiftData data = LiftData.get(server);
			if (data.buttons.remove(pos.asLong()) != null) {
				data.setDirty();
			}
		}
		super.onRemove(state, level, pos, newState, movedByPiston);
	}
}

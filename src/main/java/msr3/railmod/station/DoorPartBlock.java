package msr3.railmod.station;

import com.mojang.serialization.MapCodec;
import msr3.railmod.fare.BuilderBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The part of a wide platform door beside the block that is drawn: invisible, but stops people while shut. */
public final class DoorPartBlock extends Block implements BuilderBlock {
	public static final MapCodec<DoorPartBlock> CODEC = simpleCodec(DoorPartBlock::new);

	public DoorPartBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
				.setValue(StationBlock.OPEN, false));
	}

	@Override
	protected MapCodec<DoorPartBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(BlockStateProperties.HORIZONTAL_FACING, StationBlock.OPEN);
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return RenderShape.INVISIBLE;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return StationBlock.box(state.getValue(BlockStateProperties.HORIZONTAL_FACING), 0, 0, 6, 16, 24, 10);
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(StationBlock.OPEN) ? Shapes.empty() : getShape(state, level, pos, context);
	}

	@Override
	protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
		return 1;
	}
}

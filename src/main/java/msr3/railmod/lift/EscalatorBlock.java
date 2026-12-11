package msr3.railmod.lift;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * One step of an escalator: lay them like stairs. It carries whoever stands on it up the stairs, or down after a
 * sneaking use with an empty hand.
 */
public final class EscalatorBlock extends HorizontalDirectionalBlock {
	public static final MapCodec<EscalatorBlock> CODEC = simpleCodec(EscalatorBlock::new);
	public static final BooleanProperty DOWN = BooleanProperty.create("down");
	private static final double PUSH = 0.035;

	public EscalatorBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(DOWN, false));
	}

	@Override
	protected MapCodec<EscalatorBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, DOWN);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		// it climbs the way the builder looks
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		VoxelShape back = switch (state.getValue(FACING)) {
			case NORTH -> Block.box(0, 8, 0, 16, 16, 8);
			case SOUTH -> Block.box(0, 8, 8, 16, 16, 16);
			case WEST -> Block.box(0, 8, 0, 8, 16, 16);
			default -> Block.box(8, 8, 0, 16, 16, 16);
		};
		return Shapes.or(Block.box(0, 0, 0, 16, 8, 16), back);
	}

	@Override
	public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
		// players are carried (see Lifts); loose things are pushed along
		if (level.isClientSide || entity instanceof Player) {
			return;
		}
		Direction way = state.getValue(DOWN) ? state.getValue(FACING).getOpposite() : state.getValue(FACING);
		Vec3 motion = entity.getDeltaMovement();
		entity.setDeltaMovement(motion.x + way.getStepX() * PUSH, motion.y, motion.z + way.getStepZ() * PUSH);
	}

	@Override
	protected VoxelShape getOcclusionShape(BlockState state) {
		return Shapes.empty();
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (!player.isShiftKeyDown()) {
			return InteractionResult.PASS;
		}
		if (!level.isClientSide) {
			boolean down = !state.getValue(DOWN);
			// the whole flight turns round together
			for (int step = -64; step <= 64; step++) {
				BlockPos other = pos.relative(state.getValue(FACING), step).above(step);
				BlockState there = level.getBlockState(other);
				if (there.is(this) && there.getValue(FACING) == state.getValue(FACING)) {
					level.setBlock(other, there.setValue(DOWN, down), Block.UPDATE_ALL);
				}
			}
			player.displayClientMessage(Component.translatable(down ? "msr3railmod.lift.down" : "msr3railmod.lift.up"), true);
		}
		return InteractionResult.SUCCESS;
	}
}

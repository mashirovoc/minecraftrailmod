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

import java.util.ArrayList;
import java.util.List;

/**
 * One step of an escalator, or one length of a moving walkway: laid like stairs it climbs, laid level it runs flat.
 * Two side by side make one of double width (no more). The handrails stand outside the block, leaving all of it to
 * walk on. It carries up (or forwards), or the other way after a sneaking use with an empty hand.
 */
public final class EscalatorBlock extends HorizontalDirectionalBlock {
	public static final MapCodec<EscalatorBlock> CODEC = simpleCodec(EscalatorBlock::new);
	public static final BooleanProperty DOWN = BooleanProperty.create("down");
	public static final BooleanProperty FLAT = BooleanProperty.create("flat");
	/** Whether the other half of a double one is at that side, seen looking the way it faces. */
	public static final BooleanProperty LEFT = BooleanProperty.create("left");
	public static final BooleanProperty RIGHT = BooleanProperty.create("right");
	private static final double PUSH = 0.035;
	private static final int REACH = 64;

	public EscalatorBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(DOWN, false)
				.setValue(FLAT, false).setValue(LEFT, false).setValue(RIGHT, false));
	}

	@Override
	protected MapCodec<EscalatorBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, DOWN, FLAT, LEFT, RIGHT);
	}

	boolean part(BlockGetter level, BlockPos pos, Direction facing) {
		BlockState state = level.getBlockState(pos);
		return state.is(this) && state.getValue(FACING) == facing;
	}

	/** The next block of a flight the way it faces: a step up, else level; null at the end. */
	BlockPos next(BlockGetter level, BlockPos pos, Direction facing) {
		BlockPos up = pos.relative(facing).above();
		return part(level, up, facing) ? up : part(level, pos.relative(facing), facing) ? pos.relative(facing) : null;
	}

	BlockPos before(BlockGetter level, BlockPos pos, Direction facing) {
		BlockPos down = pos.relative(facing, -1).below();
		return part(level, down, facing) ? down
				: part(level, pos.relative(facing, -1), facing) ? pos.relative(facing, -1) : null;
	}

	/** How a block looks among its neighbours. */
	private BlockState shaped(BlockGetter level, BlockPos pos, BlockState state) {
		Direction facing = state.getValue(FACING);
		boolean ahead = part(level, pos.relative(facing), facing);
		// the top step of a flight is still a step, unless a level length goes on from it
		boolean climbs = part(level, pos.relative(facing).above(), facing)
				|| !ahead && part(level, pos.relative(facing, -1).below(), facing);
		boolean level_ = ahead || part(level, pos.relative(facing, -1), facing);
		return state.setValue(FLAT, !climbs && level_)
				.setValue(LEFT, part(level, pos.relative(facing.getCounterClockWise()), facing))
				.setValue(RIGHT, part(level, pos.relative(facing.getClockWise()), facing));
	}

	private void reshape(Level level, BlockPos pos) {
		for (int along = -1; along <= 1; along++) {
			for (int side = -1; side <= 1; side++) {
				for (int up = -1; up <= 1; up++) {
					BlockPos at = pos.offset(along, up, side);
					BlockState state = level.getBlockState(at);
					if (state.is(this)) {
						level.setBlock(at, shaped(level, at, state), Block.UPDATE_CLIENTS);
					}
					// the same for a flight running the other way across
					BlockPos across = pos.offset(side, up, along);
					BlockState other = level.getBlockState(across);
					if (other.is(this)) {
						level.setBlock(across, shaped(level, across, other), Block.UPDATE_CLIENTS);
					}
				}
			}
		}
	}

	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
		if (!level.isClientSide && !oldState.is(this)) {
			reshape(level, pos);
		}
	}

	@Override
	protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
		super.onRemove(state, level, pos, newState, movedByPiston);
		if (!level.isClientSide && !newState.is(this)) {
			reshape(level, pos);
		}
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		// it climbs the way the builder looks; set beside one it takes that one's way
		Level level = context.getLevel();
		BlockPos pos = context.getClickedPos();
		Direction facing = context.getHorizontalDirection();
		for (Direction side : new Direction[] {facing.getCounterClockWise(), facing.getClockWise()}) {
			BlockPos beside = pos.relative(side);
			if (part(level, beside, facing) && (part(level, beside.relative(side), facing)
					|| part(level, pos.relative(side.getOpposite()), facing))) {
				if (context.getPlayer() != null) {
					context.getPlayer().displayClientMessage(Component.translatable("msr3railmod.lift.too_wide"), true);
				}
				return null;
			}
		}
		BlockState state = defaultBlockState().setValue(FACING, facing);
		for (Direction side : new Direction[] {facing.getCounterClockWise(), facing.getClockWise()}) {
			if (part(level, pos.relative(side), facing)) {
				state = state.setValue(DOWN, level.getBlockState(pos.relative(side)).getValue(DOWN));
			}
		}
		return shaped(level, pos, state);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		VoxelShape base = Block.box(0, 0, 0, 16, 8, 16);
		if (state.getValue(FLAT)) {
			return base;
		}
		VoxelShape back = switch (state.getValue(FACING)) {
			case NORTH -> Block.box(0, 8, 0, 16, 16, 8);
			case SOUTH -> Block.box(0, 8, 8, 16, 16, 16);
			case WEST -> Block.box(0, 8, 0, 8, 16, 16);
			default -> Block.box(8, 8, 0, 16, 16, 16);
		};
		return Shapes.or(base, back);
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
			Direction facing = state.getValue(FACING);
			// the whole flight turns round together, both halves of a double one
			List<BlockPos> flight = new ArrayList<>(List.of(pos));
			for (BlockPos at = next(level, pos, facing); at != null && flight.size() < REACH; at = next(level, at, facing)) {
				flight.add(at);
			}
			for (BlockPos at = before(level, pos, facing); at != null && flight.size() < REACH * 2; at = before(level, at, facing)) {
				flight.add(at);
			}
			for (BlockPos at : flight) {
				for (BlockPos each : new BlockPos[] {at, at.relative(facing.getCounterClockWise()), at.relative(facing.getClockWise())}) {
					if (part(level, each, facing)) {
						level.setBlock(each, level.getBlockState(each).setValue(DOWN, down), Block.UPDATE_ALL);
					}
				}
			}
			player.displayClientMessage(Component.translatable(down ? "msr3railmod.lift.down" : "msr3railmod.lift.up"), true);
		}
		return InteractionResult.SUCCESS;
	}
}

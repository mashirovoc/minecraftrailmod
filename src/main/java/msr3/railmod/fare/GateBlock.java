package msr3.railmod.fare;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Locale;

/**
 * A ticket gate (SPEC §13.3). Right-click with a ticket or IC card; the flaps open for
 * three seconds. A builder sneak-clicks with an empty hand to switch entry, exit, both.
 */
public final class GateBlock extends Block implements EntityBlock, BuilderBlock {
	public enum Mode implements StringRepresentable {
		BOTH, ENTRY, EXIT;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	public static final MapCodec<GateBlock> CODEC = simpleCodec(GateBlock::new);
	public static final EnumProperty<Mode> MODE = EnumProperty.create("mode", Mode.class);
	public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
	private static final int OPEN_TICKS = 60;

	// posts at both sides of the passage; 1.5 blocks high so the closed gate cannot be jumped
	private static final VoxelShape POSTS_NS = Shapes.or(box(0, 0, 0, 2, 16, 16), box(14, 0, 0, 16, 16, 16));
	private static final VoxelShape POSTS_EW = Shapes.or(box(0, 0, 0, 16, 16, 2), box(0, 0, 14, 16, 16, 16));
	private static final VoxelShape CLOSED_NS = Shapes.or(POSTS_NS, box(2, 0, 7, 14, 24, 9));
	private static final VoxelShape CLOSED_EW = Shapes.or(POSTS_EW, box(7, 0, 2, 9, 24, 14));

	public GateBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
				.setValue(MODE, Mode.BOTH).setValue(OPEN, false));
	}

	@Override
	protected MapCodec<GateBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(BlockStateProperties.HORIZONTAL_FACING, MODE, OPEN, Looks.CUSTOM);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, context.getHorizontalDirection());
	}

	private static boolean northSouth(BlockState state) {
		return state.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis() == Direction.Axis.Z;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return northSouth(state) ? POSTS_NS : POSTS_EW;
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		if (state.getValue(OPEN)) {
			return northSouth(state) ? POSTS_NS : POSTS_EW;
		}
		return northSouth(state) ? CLOSED_NS : CLOSED_EW;
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
			InteractionHand hand, BlockHitResult hit) {
		if (!(stack.getItem() instanceof PassItem)) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (player instanceof ServerPlayer serverPlayer && !state.getValue(OPEN)
				&& Gates.pass(serverPlayer, stack, pos, state.getValue(MODE))) {
			level.setBlock(pos, state.setValue(OPEN, true), Block.UPDATE_ALL);
			level.scheduleTick(pos, this, OPEN_TICKS);
			GateSoundPayload.send(serverPlayer.serverLevel(), pos, false);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
			BlockHitResult hit) {
		if (player instanceof ServerPlayer serverPlayer) {
			if (!player.isShiftKeyDown() || !Looks.open(serverPlayer, pos, state)) {
				serverPlayer.displayClientMessage(Component.translatable("msr3railmod.gate.need_pass"), true);
			}
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		level.setBlock(pos, state.setValue(OPEN, false), Block.UPDATE_ALL);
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

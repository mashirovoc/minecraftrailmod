package msr3.railmod.signal;

import com.mojang.serialization.MapCodec;
import msr3.railmod.fare.BuilderBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The signal block: reads trains from the markers and signals linked to it (with the signal
 * link item), and by its rules limits the signals and gives a redstone signal.
 */
public final class SignalControlBlock extends Block implements EntityBlock, BuilderBlock {
	public static final MapCodec<SignalControlBlock> CODEC = simpleCodec(SignalControlBlock::new);
	public static final IntegerProperty POWER = IntegerProperty.create("power", 0, 15);

	public SignalControlBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(POWER, 0));
	}

	@Override
	protected MapCodec<SignalControlBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(POWER);
	}

	@Override
	protected boolean isSignalSource(BlockState state) {
		return true;
	}

	@Override
	protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return state.getValue(POWER);
	}

	@Override
	protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return state.getValue(POWER);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
			BlockHitResult hit) {
		if (player instanceof ServerPlayer serverPlayer) {
			SignalBlocks.open(serverPlayer, pos);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new SignalControlEntity(pos, state);
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
			BlockEntityType<T> blockEntityType) {
		if (level.isClientSide || blockEntityType != SignalBlocks.ENTITY) {
			return null;
		}
		return (BlockEntityTicker<T>) (BlockEntityTicker<SignalControlEntity>) (l, pos, st, entity) -> {
			if (l instanceof ServerLevel server) {
				long phase = server.getGameTime() + pos.asLong();
				if (phase % 10 == 0) {
					entity.evaluate(server);
				}
				if (phase % 20 == 0) {
					SignalBlocks.pushToViewers(server, pos, entity);
				}
			}
		};
	}
}

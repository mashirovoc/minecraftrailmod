package msr3.railmod.station;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import msr3.railmod.fare.BuilderBlock;
import msr3.railmod.fare.Looks;
import msr3.railmod.fare.MachineEntity;
import msr3.railmod.rtm.RtmPacks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Locale;
import java.util.UUID;

/**
 * Station name sign, departure board, platform door and signal. All are drawn by the client
 * (see StationRenderer); the server keeps their settings and works out what they show.
 */
public final class StationBlock extends Block implements EntityBlock, BuilderBlock {
	public enum Type implements StringRepresentable {
		SIGN_A, SIGN_B, BOARD_A, BOARD_B, DOOR, SIGNAL, ROUTE_MAP, LINE_SIGN, WAY_SIGN;

		/** A guide sign: a click (not sneaking) changes which line it shows, or where its arrow points. */
		public boolean guide() {
			return this == ROUTE_MAP || this == LINE_SIGN || this == WAY_SIGN;
		}

		public static final com.mojang.serialization.Codec<Type> CODEC = StringRepresentable.fromEnum(Type::values);

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	public static final MapCodec<StationBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Type.CODEC.fieldOf("type").forGetter(StationBlock::type), propertiesCodec()).apply(i, StationBlock::new));
	public static final BooleanProperty OPEN = BlockStateProperties.OPEN;

	private final Type type;

	public StationBlock(Type type, Properties properties) {
		super(properties);
		this.type = type;
		registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
				.setValue(Looks.CUSTOM, false).setValue(OPEN, false));
	}

	public Type type() {
		return type;
	}

	@Override
	protected MapCodec<StationBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(BlockStateProperties.HORIZONTAL_FACING, Looks.CUSTOM, OPEN);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,
				context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return RenderShape.INVISIBLE;
	}

	/** A box in the frame of a block facing north, turned to the way this one faces. */
	static VoxelShape box(Direction facing, double x0, double y0, double z0, double x1, double y1, double z1) {
		double ax0 = x0;
		double az0 = z0;
		double ax1 = x1;
		double az1 = z1;
		// north is the base; a quarter turn clockwise takes (x, z) to (16 - z, x)
		int turns = switch (facing) {
			case EAST -> 1;
			case SOUTH -> 2;
			case WEST -> 3;
			default -> 0;
		};
		for (int i = 0; i < turns; i++) {
			double nx0 = 16 - az1;
			double nx1 = 16 - az0;
			double nz0 = ax0;
			double nz1 = ax1;
			ax0 = nx0;
			ax1 = nx1;
			az0 = nz0;
			az1 = nz1;
		}
		return Block.box(ax0, y0, az0, ax1, y1, az1);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
		return switch (type) {
			case SIGN_A, SIGN_B, BOARD_A, BOARD_B, ROUTE_MAP, LINE_SIGN, WAY_SIGN -> box(facing, 0, 4, 12, 16, 16, 16);
			case DOOR -> box(facing, 0, 0, 6, 16, 24, 10);
			case SIGNAL -> box(facing, 6, 0, 6, 10, 16, 10);
		};
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		if (type == Type.DOOR) {
			return state.getValue(OPEN) ? Shapes.empty() : getShape(state, level, pos, context);
		}
		return type == Type.SIGNAL ? getShape(state, level, pos, context) : Shapes.empty();
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
			net.minecraft.world.phys.BlockHitResult hit) {
		if (player instanceof ServerPlayer serverPlayer && player.isShiftKeyDown()) {
			Looks.open(serverPlayer, pos, state);
		} else if (player instanceof ServerPlayer builder && type.guide()
				&& msr3.railmod.permission.RailPermissions.can(builder, msr3.railmod.permission.RailPermissions.TRACK_EDIT)
				&& level.getBlockEntity(pos) instanceof MachineEntity entity) {
			// these have no pack models: the model field keeps which line or arrow is chosen
			entity.setModel(Integer.toString((variant(entity) + 1) % 60));
			refresh(builder.serverLevel(), pos, entity);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new MachineEntity(StationBlocks.ENTITY, pos, state);
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
			BlockEntityType<T> blockEntityType) {
		if (level.isClientSide || blockEntityType != StationBlocks.ENTITY) {
			return null;
		}
		return (BlockEntityTicker<T>) (BlockEntityTicker<MachineEntity>) (l, pos, st, entity) -> {
			if (l instanceof ServerLevel server && (server.getGameTime() + pos.asLong()) % (type == Type.DOOR ? 5 : 20) == 0) {
				refresh(server, pos, entity);
			}
		};
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
		if (level instanceof ServerLevel server && server.getBlockEntity(pos) instanceof MachineEntity entity) {
			refresh(server, pos, entity);
		}
	}

	private static int variant(MachineEntity entity) {
		try {
			return Math.max(0, Integer.parseInt(entity.model()));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	/** The marker this block follows: the one set by hand, else the nearest. */
	public UUID effectiveLink(ServerLevel level, BlockPos pos, MachineEntity entity) {
		if (entity.link() != null) {
			return entity.link();
		}
		return StationInfo.nearest(level, pos, type == Type.SIGNAL, type == Type.SIGNAL ? 14 : 24);
	}

	/** Brings what the block shows up to date; for a door also its open state and parts. */
	public void refresh(ServerLevel level, BlockPos pos, MachineEntity entity) {
		BlockState state = level.getBlockState(pos);
		if (!(state.getBlock() instanceof StationBlock)) {
			return;
		}
		UUID link = effectiveLink(level, pos, entity);
		switch (type) {
			case SIGN_A, SIGN_B -> entity.setInfo(StationInfo.sign(level, link,
					state.getValue(BlockStateProperties.HORIZONTAL_FACING)));
			case ROUTE_MAP, LINE_SIGN, WAY_SIGN -> entity.setInfo(StationInfo.guide(level, link, variant(entity)));
			case BOARD_A, BOARD_B -> {
				java.util.List<UUID> links = new java.util.ArrayList<>();
				if (link != null) {
					links.add(link);
				}
				links.addAll(entity.more());
				entity.setInfo(StationInfo.board(level, links));
			}
			case DOOR -> {
				boolean open = StationInfo.doorsOpen(level, link);
				if (open != state.getValue(OPEN)) {
					level.setBlock(pos, state.setValue(OPEN, open), Block.UPDATE_ALL);
					DoorSoundPayload.send(level, pos, open);
				}
				DoorParts.sync(level, pos, level.getBlockState(pos), entity);
			}
			case SIGNAL -> {
				var info = new net.minecraft.nbt.CompoundTag();
				if (link != null) {
					info.putUUID("signal", link);
				}
				entity.setInfo(info);
			}
		}
	}

	@Override
	protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
		if (!state.is(newState.getBlock()) && level instanceof ServerLevel server && type == Type.DOOR) {
			DoorParts.remove(server, pos, state);
		}
		super.onRemove(state, level, pos, newState, movedByPiston);
	}

	/** True if a pack model of this kind is worn (for the renderer). */
	public boolean hasModel(MachineEntity entity) {
		return RtmPacks.machines().containsKey(entity.model());
	}
}

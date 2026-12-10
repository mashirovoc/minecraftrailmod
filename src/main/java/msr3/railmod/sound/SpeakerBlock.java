package msr3.railmod.sound;

import com.mojang.serialization.MapCodec;
import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A station speaker. It plays announcements and melodies for a platform. Without a model it cannot be seen, or
 * even pointed at, except by someone holding one of the mod's items.
 */
public final class SpeakerBlock extends BaseEntityBlock {
	public static final MapCodec<SpeakerBlock> CODEC = simpleCodec(SpeakerBlock::new);
	private static final VoxelShape SHAPE = Block.box(4, 4, 4, 12, 12, 12);

	public SpeakerBlock(Properties properties) {
		super(properties);
	}

	public static boolean holdsOurs(Player player) {
		return BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).getNamespace().equals(RailMod.MOD_ID)
				|| BuiltInRegistries.ITEM.getKey(player.getOffhandItem().getItem()).getNamespace().equals(RailMod.MOD_ID);
	}

	@Override
	protected MapCodec<SpeakerBlock> codec() {
		return CODEC;
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return RenderShape.INVISIBLE;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		boolean shown = context instanceof EntityCollisionContext entity && entity.getEntity() instanceof Player player
				&& holdsOurs(player)
				|| level.getBlockEntity(pos) instanceof SpeakerEntity speaker && !speaker.model().isEmpty();
		return shown ? SHAPE : Shapes.empty();
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return Shapes.empty();
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
			BlockHitResult hit) {
		if (player instanceof ServerPlayer server) {
			Speakers.open(server, pos);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected InteractionResult useItemOn(net.minecraft.world.item.ItemStack stack, BlockState state, Level level,
			BlockPos pos, Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
		return useWithoutItem(state, level, pos, player, hit);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new SpeakerEntity(pos, state);
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		if (level.isClientSide || type != Speakers.ENTITY) {
			return null;
		}
		return (BlockEntityTicker<T>) (BlockEntityTicker<SpeakerEntity>) (l, pos, st, speaker) -> {
			if (l instanceof ServerLevel server && (server.getGameTime() + pos.asLong()) % 10 == 0) {
				speaker.tick(server);
			}
		};
	}
}

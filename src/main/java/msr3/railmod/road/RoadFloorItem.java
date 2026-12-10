package msr3.railmod.road;

import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.Vec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Paves the ground along a drawn road with ordinary blocks. Sneak and use on a block chooses the paving, sneak
 * and use on nothing changes the width, use on a road paves that piece. Half-block steps take the block's slab.
 */
public final class RoadFloorItem extends RoadItem {
	private record Choice(Block block, int width) {
	}

	private static final Map<UUID, Choice> CHOICES = new HashMap<>();

	public RoadFloorItem(Properties properties) {
		super(properties);
	}

	@Override
	protected boolean onUse(ServerPlayer player, RoadData data, Vec aim, UseOnContext clicked) {
		Choice choice = CHOICES.getOrDefault(player.getUUID(), new Choice(Blocks.STONE, 4));
		if (player.isShiftKeyDown()) {
			if (clicked != null) {
				Block block = player.level().getBlockState(clicked.getClickedPos()).getBlock();
				CHOICES.put(player.getUUID(), new Choice(block, choice.width()));
				message(player, "msr3railmod.road.paving", block.getName());
			} else {
				int width = choice.width() >= 8 ? 3 : choice.width() + 1;
				CHOICES.put(player.getUUID(), new Choice(choice.block(), width));
				message(player, "msr3railmod.road.width", width);
			}
			return false;
		}
		var hit = aim == null ? null : data.lines().nearestSegment(aim, 3);
		if (hit == null) {
			message(player, "msr3railmod.error.not_found");
			return false;
		}
		message(player, "msr3railmod.road.paved",
				pave(player.serverLevel(), data.lines().curve(hit.segment()), choice.block(), choice.width()));
		return false;
	}

	/** Lays the surface at the line's height, to the nearest half block; returns how many blocks were set. */
	static int pave(ServerLevel level, TrackCurve curve, Block block, int width) {
		ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
		Block slab = block instanceof SlabBlock ? block : BuiltInRegistries.BLOCK
				.getOptional(ResourceLocation.fromNamespaceAndPath(id.getNamespace(), id.getPath() + "_slab")).orElse(null);
		BlockState full = block instanceof SlabBlock ? block.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE)
				: block.defaultBlockState();
		Map<Long, Integer> tops = new HashMap<>();
		for (double s = 0; s <= curve.length(); s += 0.25) {
			Vec at = curve.position(s);
			Vec ahead = curve.tangent(s);
			double length = Math.max(1e-6, Math.hypot(ahead.x(), ahead.z()));
			for (double across = -width / 2.0 + 0.25; across <= width / 2.0 - 0.25 + 1e-9; across += 0.25) {
				int x = (int) Math.floor(at.x() - ahead.z() / length * across);
				int z = (int) Math.floor(at.z() + ahead.x() / length * across);
				// in half blocks
				tops.putIfAbsent(BlockPos.asLong(x, 0, z), (int) Math.round(at.y() * 2));
			}
		}
		int set = 0;
		for (var cell : tops.entrySet()) {
			int halves = cell.getValue();
			boolean half = Math.floorMod(halves, 2) == 1 && slab != null;
			int y = half ? Math.floorDiv(halves, 2) : Math.floorDiv(halves + 1, 2) - 1;
			BlockPos pos = new BlockPos(BlockPos.getX(cell.getKey()), y, BlockPos.getZ(cell.getKey()));
			BlockState there = level.getBlockState(pos);
			// things with contents and the unbreakable stay
			if (!there.hasBlockEntity() && (there.isAir() || there.getDestroySpeed(level, pos) >= 0)) {
				level.setBlock(pos, half ? slab.defaultBlockState() : full, Block.UPDATE_ALL);
				set++;
			}
			// grass and the like may not stick up through the road
			BlockPos above = pos.above();
			if (!level.getBlockState(above).isAir() && level.getBlockState(above).canBeReplaced()) {
				level.setBlock(above, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			}
		}
		return set;
	}
}

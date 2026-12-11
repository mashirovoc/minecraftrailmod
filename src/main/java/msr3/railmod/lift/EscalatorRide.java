package msr3.railmod.lift;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Carries a rider along a flight of steps and level lengths in an even motion. Both sides work out the way from the
 * same few things and the time passed, so that nothing jerks as positions arrive over the network.
 *
 * <p>The shape of the flight is a letter for each block from its start: U climbs to the next one, F runs level
 * (to the next one, or ends it), S is a last block that climbs.
 */
public final class EscalatorRide extends Entity implements StandingRide {
	/** Blocks a tick along the flight. */
	private static final double SPEED = 0.06;
	private static final EntityDataAccessor<BlockPos> START =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.BLOCK_POS);
	private static final EntityDataAccessor<Direction> FACING =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.DIRECTION);
	private static final EntityDataAccessor<String> SHAPE =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<Float> FROM =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.FLOAT);
	/** How far to the right of the middle of the blocks the rider stands. */
	private static final EntityDataAccessor<Float> ASIDE =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Boolean> DOWN =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.BOOLEAN);

	public EscalatorRide(EntityType<? extends EscalatorRide> type, Level level) {
		super(type, level);
		noPhysics = true;
	}

	/** from is how far along the flight the rider stepped on, counted from the near edge of its first block. */
	void set(BlockPos start, Direction facing, String shape, float from, float aside, boolean down) {
		entityData.set(START, start);
		entityData.set(FACING, facing);
		entityData.set(SHAPE, shape);
		entityData.set(FROM, from);
		entityData.set(ASIDE, aside);
		entityData.set(DOWN, down);
		Vec3 at = at(from);
		moveTo(at.x, at.y, at.z, getYRot(), 0);
	}

	/** The height of the way, above the first block, at a distance along it. */
	static double height(String shape, double along) {
		if (shape.isEmpty()) {
			return 0;
		}
		int block = Mth.clamp((int) Math.floor(along), 0, shape.length() - 1);
		int level = 0;
		for (int i = 0; i < block; i++) {
			level += shape.charAt(i) == 'U' ? 1 : 0;
		}
		char kind = shape.charAt(block);
		if (kind == 'F') {
			return level + 0.5;
		}
		double height = level + 0.5 + (along - block);
		return Math.max(0, kind == 'S' ? Math.min(height, level + 1) : height);
	}

	private Vec3 at(double along) {
		BlockPos start = entityData.get(START);
		Direction facing = entityData.get(FACING);
		Direction right = facing.getClockWise();
		double offset = along - 0.5;
		double aside = entityData.get(ASIDE);
		return new Vec3(start.getX() + 0.5 + facing.getStepX() * offset + right.getStepX() * aside,
				start.getY() + height(entityData.get(SHAPE), along),
				start.getZ() + 0.5 + facing.getStepZ() * offset + right.getStepZ() * aside);
	}

	@Override
	public void tick() {
		super.tick();
		String shape = entityData.get(SHAPE);
		boolean down = entityData.get(DOWN);
		// a little way past the end, onto the floor beyond
		double end = down ? (shape.startsWith("F") ? -0.4 : -0.6) : shape.length() + (shape.endsWith("F") ? 0.4 : 0.5);
		double along = entityData.get(FROM) + (down ? -SPEED : SPEED) * tickCount;
		boolean there = down ? along <= end : along >= end;
		Vec3 at = at(there ? end : along);
		setPos(at.x, at.y, at.z);
		if (level().isClientSide) {
			return;
		}
		if (tickCount == 2 && getFirstPassenger() instanceof ServerPlayer player) {
			// the game says "press shift to dismount", which does not apply here
			player.displayClientMessage(Component.empty(), true);
		}
		if (there || getPassengers().isEmpty()) {
			var riders = java.util.List.copyOf(getPassengers());
			ejectPassengers();
			// a floor level with or a little above the end is stepped up onto, not fallen through
			double floor = at.y;
			BlockPos under = BlockPos.containing(at.x, at.y + 0.01, at.z);
			var shape_ = level().getBlockState(under).getCollisionShape(level(), under);
			if (!shape_.isEmpty() && under.getY() + shape_.max(Direction.Axis.Y) > floor) {
				floor = under.getY() + shape_.max(Direction.Axis.Y);
			}
			double y = floor;
			riders.forEach(r -> r.teleportTo(at.x, y, at.z));
			discard();
		}
	}

	@Override
	protected void positionRider(Entity passenger, Entity.MoveFunction move) {
		move.accept(passenger, getX(), getY(), getZ());
	}

	@Override
	public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
		return position();
	}

	@Override
	public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
		// the way is worked out here; positions from the server would only make it jerk
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		builder.define(START, BlockPos.ZERO);
		builder.define(FACING, Direction.NORTH);
		builder.define(SHAPE, "");
		builder.define(FROM, 0f);
		builder.define(ASIDE, 0f);
		builder.define(DOWN, false);
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		return false;
	}

	@Override
	protected void readAdditionalSaveData(CompoundTag tag) {
	}

	@Override
	protected void addAdditionalSaveData(CompoundTag tag) {
	}

	@Override
	public boolean shouldBeSaved() {
		return false;
	}

	@Override
	public boolean saveAsPassenger(CompoundTag tag) {
		return false;
	}
}

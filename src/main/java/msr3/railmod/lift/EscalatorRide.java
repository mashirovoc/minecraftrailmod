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
 * Carries a rider along a flight of escalator steps in a straight, even line. Both sides work out the way from the
 * same few numbers and the time passed, so that nothing jerks as positions arrive over the network.
 */
public final class EscalatorRide extends Entity implements StandingRide {
	/** Blocks a tick along the flight. */
	private static final double SPEED = 0.06;
	private static final EntityDataAccessor<BlockPos> BOTTOM =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.BLOCK_POS);
	private static final EntityDataAccessor<Direction> FACING =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.DIRECTION);
	private static final EntityDataAccessor<Integer> STEPS =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Float> FROM =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Boolean> DOWN =
			SynchedEntityData.defineId(EscalatorRide.class, EntityDataSerializers.BOOLEAN);

	public EscalatorRide(EntityType<? extends EscalatorRide> type, Level level) {
		super(type, level);
		noPhysics = true;
	}

	/** from is how far along the flight the rider stepped on, counted from the foot of the lowest step. */
	void set(BlockPos bottom, Direction facing, int steps, float from, boolean down) {
		entityData.set(BOTTOM, bottom);
		entityData.set(FACING, facing);
		entityData.set(STEPS, steps);
		entityData.set(FROM, from);
		entityData.set(DOWN, down);
		Vec3 at = at(from);
		moveTo(at.x, at.y, at.z, getYRot(), 0);
	}

	private Vec3 at(double along) {
		BlockPos bottom = entityData.get(BOTTOM);
		Direction facing = entityData.get(FACING);
		double offset = along - 0.5;
		double height = Mth.clamp(bottom.getY() + 0.5 + along, bottom.getY(), bottom.getY() + entityData.get(STEPS));
		return new Vec3(bottom.getX() + 0.5 + facing.getStepX() * offset, height, bottom.getZ() + 0.5 + facing.getStepZ() * offset);
	}

	@Override
	public void tick() {
		super.tick();
		boolean down = entityData.get(DOWN);
		double end = down ? -0.6 : entityData.get(STEPS) + 0.5;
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
			riders.forEach(r -> r.teleportTo(at.x, at.y, at.z));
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
		builder.define(BOTTOM, BlockPos.ZERO);
		builder.define(FACING, Direction.NORTH);
		builder.define(STEPS, 0);
		builder.define(FROM, 0f);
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

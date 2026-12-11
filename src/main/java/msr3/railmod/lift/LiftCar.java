package msr3.railmod.lift;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The cab of a lift: stands at a floor until called or told where to go. Both sides move it towards the same height,
 * so that it runs evenly.
 */
public final class LiftCar extends Entity implements StandingRide {
	private static final double SPEED = 0.16;
	/** Ticks the cab stays at a floor before answering the next call. */
	private static final int STAY = 60;
	private static final EntityDataAccessor<Float> TARGET =
			SynchedEntityData.defineId(LiftCar.class, EntityDataSerializers.FLOAT);
	private final Deque<Integer> calls = new ArrayDeque<>();
	private boolean moving;
	private int standing;

	public LiftCar(EntityType<? extends LiftCar> type, Level level) {
		super(type, level);
		noPhysics = true;
	}

	/** height is that of the cab floor, one above the floor block. */
	void place(double x, double height, double z) {
		entityData.set(TARGET, (float) height);
		moveTo(x, height, z, 0, 0);
	}

	boolean moving() {
		return moving;
	}

	/** The cab floor height it is at or on its way to. */
	double target() {
		return entityData.get(TARGET);
	}

	void go(double height) {
		entityData.set(TARGET, (float) height);
		moving = true;
	}

	/** Asks the cab to come to a floor block's height when it is free. */
	void call(int floor) {
		if (!calls.contains(floor) && calls.size() < 16) {
			calls.add(floor);
		}
	}

	@Override
	public void tick() {
		super.tick();
		double target = target();
		double left = target - getY();
		setPos(getX(), Math.abs(left) <= SPEED ? target : getY() + Math.signum(left) * SPEED, getZ());
		if (!(level() instanceof ServerLevel server)) {
			return;
		}
		if (moving && getY() == target) {
			moving = false;
			standing = 0;
			var riders = java.util.List.copyOf(getPassengers());
			ejectPassengers();
			riders.forEach(r -> r.teleportTo(r.getX(), target, r.getZ()));
			Lifts.arrived(server, this);
		} else if (!moving && ++standing >= STAY && !calls.isEmpty()) {
			Lifts.send(server, this, calls.poll());
		}
	}

	@Override
	protected boolean canAddPassenger(Entity passenger) {
		return getPassengers().size() < 8;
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
		// the way is worked out here from the target height
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		builder.define(TARGET, 0f);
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

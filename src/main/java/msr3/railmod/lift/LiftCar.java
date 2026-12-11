package msr3.railmod.lift;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The cab of a moving lift: carries its rider to the next floor and is gone. */
public final class LiftCar extends Entity {
	private static final double SPEED = 0.16;
	private double target;

	public LiftCar(EntityType<? extends LiftCar> type, Level level) {
		super(type, level);
		noPhysics = true;
	}

	/** target is the height the rider's feet are to end at. */
	void goTo(double height) {
		target = height;
	}

	@Override
	public void tick() {
		super.tick();
		if (level().isClientSide) {
			return;
		}
		double left = target - getY();
		if (Math.abs(left) <= SPEED || getPassengers().isEmpty()) {
			var riders = java.util.List.copyOf(getPassengers());
			setPos(getX(), target, getZ());
			ejectPassengers();
			riders.forEach(r -> r.teleportTo(getX(), target, getZ()));
			discard();
			return;
		}
		setPos(getX(), getY() + Math.signum(left) * SPEED, getZ());
	}

	@Override
	protected void positionRider(Entity passenger, Entity.MoveFunction move) {
		move.accept(passenger, getX(), getY(), getZ());
	}

	@Override
	public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
		return new Vec3(getX(), getY(), getZ());
	}

	@Override
	public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
		setPos(x, y, z);
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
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

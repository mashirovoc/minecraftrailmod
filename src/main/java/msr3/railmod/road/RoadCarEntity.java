package msr3.railmod.road;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/** What is seen of a road vehicle; the simulation moves it. */
public final class RoadCarEntity extends Entity {
	private static final EntityDataAccessor<Integer> PAINT =
			SynchedEntityData.defineId(RoadCarEntity.class, EntityDataSerializers.INT);
	private int lerpSteps;
	private double lerpX;
	private double lerpY;
	private double lerpZ;
	private float lerpYaw;
	private float lerpPitch;

	public RoadCarEntity(EntityType<? extends RoadCarEntity> type, Level level) {
		super(type, level);
		noPhysics = true;
	}

	public int paint() {
		return entityData.get(PAINT);
	}

	public void setPaint(int paint) {
		entityData.set(PAINT, paint);
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		builder.define(PAINT, 0);
	}

	@Override
	public void tick() {
		super.tick();
		if (level().isClientSide && lerpSteps > 0) {
			double t = 1.0 / lerpSteps;
			setPos(getX() + (lerpX - getX()) * t, getY() + (lerpY - getY()) * t, getZ() + (lerpZ - getZ()) * t);
			setYRot((float) (getYRot() + Mth.wrapDegrees(lerpYaw - getYRot()) * t));
			setXRot((float) (getXRot() + (lerpPitch - getXRot()) * t));
			lerpSteps--;
		}
	}

	@Override
	public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
		lerpX = x;
		lerpY = y;
		lerpZ = z;
		lerpYaw = yaw;
		lerpPitch = pitch;
		lerpSteps = 3;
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
}

package msr3.railmod.fare;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;

/** Where a ride began: the gate's position and dimension. */
public record Trip(BlockPos from, String dimension) {
	public static final Codec<Trip> CODEC = RecordCodecBuilder.create(i -> i.group(
			BlockPos.CODEC.fieldOf("from").forGetter(Trip::from),
			Codec.STRING.fieldOf("dimension").forGetter(Trip::dimension)).apply(i, Trip::new));
}

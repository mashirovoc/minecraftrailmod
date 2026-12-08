package msr3.railmod.fare;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Optional;

/** What a ticket or IC card holds: money (ticket value or card balance) and a ride under way. */
public record Pass(int yen, Optional<Trip> trip) {
	public static final Codec<Pass> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.INT.fieldOf("yen").forGetter(Pass::yen),
			Trip.CODEC.optionalFieldOf("trip").forGetter(Pass::trip)).apply(i, Pass::new));
}

package msr3.railmod.client.mixin;

import com.mojang.blaze3d.audio.Library;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The game keeps at most 8 of the sound device's voices for streamed sounds, and one train's pack sounds alone
 * use most of them. Give streaming a quarter of the device, up to 64; the rest stays for ordinary sounds.
 */
@Mixin(Library.class)
abstract class LibraryMixin {
	@Redirect(method = "init", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(III)I", ordinal = 0))
	private int msr3$moreStreams(int root, int min, int max) {
		// root is the square root of the number of voices the device has
		return Math.max(Mth.clamp(root, min, max), Math.min(64, root * root / 4));
	}
}

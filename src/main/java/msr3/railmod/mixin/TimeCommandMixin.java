package msr3.railmod.mixin;

import com.mojang.brigadier.CommandDispatcher;
import msr3.railmod.RailMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.TimeCommand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaves out /time (see disableTimeCommand in the config). */
@Mixin(TimeCommand.class)
public abstract class TimeCommandMixin {
	@Inject(method = "register", at = @At("HEAD"), cancellable = true)
	private static void msr3railmod$noTime(CommandDispatcher<CommandSourceStack> dispatcher, CallbackInfo ci) {
		if (RailMod.config().disableTimeCommand) {
			ci.cancel();
		}
	}
}

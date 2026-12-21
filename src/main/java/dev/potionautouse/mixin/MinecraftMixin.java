package dev.potionautouse.mixin;

import dev.potionautouse.PotionUseManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	/**
	 * Vanilla releases a using item when the right-click key is up. During an
	 * automatic potion drink that key is not held, so keep item use alive.
	 */
	@Redirect(
			method = "handleKeybinds",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;releaseUsingItem(Lnet/minecraft/world/entity/player/Player;)V"
			)
	)
	private void potionautouse$keepAutomaticUse(MultiPlayerGameMode gameMode, Player player) {
		if (!PotionUseManager.shouldLockUse()) {
			gameMode.releaseUsingItem(player);
		}
	}
}

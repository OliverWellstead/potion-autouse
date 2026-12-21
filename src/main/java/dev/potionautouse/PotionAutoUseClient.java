package dev.potionautouse;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public final class PotionAutoUseClient implements ClientModInitializer {
	public static final String MOD_ID = "potionautouse";

	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
			Identifier.fromNamespaceAndPath(MOD_ID, "main")
	);

	private static final KeyMapping USE_POTIONS = KeyMappingHelper.registerKeyMapping(
			new KeyMapping(
					"key.potionautouse.use_potions",
					InputConstants.Type.KEYBOARD,
					InputConstants.KEY_K,
					CATEGORY
			)
	);

	private static final KeyMapping THROW_HARMFUL = KeyMappingHelper.registerKeyMapping(
			new KeyMapping(
					"key.potionautouse.throw_harmful",
					InputConstants.Type.KEYBOARD,
					InputConstants.KEY_U,
					CATEGORY
			)
	);

	private static final KeyMapping OPEN_CONFIG = KeyMappingHelper.registerKeyMapping(
			new KeyMapping(
					"key.potionautouse.open_config",
					InputConstants.Type.KEYBOARD,
					InputConstants.KEY_J,
					CATEGORY
			)
	);

	private final PotionUseManager manager = new PotionUseManager();

	@Override
	public void onInitializeClient() {
		// Create the default config on first launch and log any problems in it.
		PotionConfig.load();

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (USE_POTIONS.consumeClick()) {
				manager.requestStart(client, PotionUseManager.Mode.NORMAL);
			}
			while (THROW_HARMFUL.consumeClick()) {
				manager.requestStart(client, PotionUseManager.Mode.ATTACK);
			}
			while (OPEN_CONFIG.consumeClick()) {
				openConfigScreen(client);
			}
			manager.tick(client);
		});
	}

	private void openConfigScreen(net.minecraft.client.Minecraft client) {
		if (client.player == null || client.gui.screen() != null) {
			return;
		}
		if (manager.isActive()) {
			client.player.sendSystemMessage(Component.translatable("screen.potionautouse.busy"));
			return;
		}
		client.gui.setScreen(new PotionConfigScreen());
	}
}

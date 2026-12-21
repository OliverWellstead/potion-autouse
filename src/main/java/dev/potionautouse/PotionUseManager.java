package dev.potionautouse;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Uses one potion for each configured type, in order.
 *
 * <p>Normal potions are drunk and splash or lingering potions are thrown. The
 * selected hotbar slot never changes. When a potion is not in that slot, it is
 * swapped into it with the normal inventory swap action, used, and then swapped
 * back. The consumed potion (or its remaining stack) therefore ends up in the
 * slot it started in.</p>
 *
 * <p>In attack mode, the mod throws configured harmful splash or lingering
 * potions at the nearest other player or mob in range. The player is aimed at
 * the target for the throw and turned back at once, so the camera does not
 * move.</p>
 */
public final class PotionUseManager {
	private static final Logger LOGGER = LoggerFactory.getLogger(PotionAutoUseClient.MOD_ID);

	/** Normal drinking takes 32 ticks. This only guards against a stalled server. */
	private static final int USE_TIMEOUT_TICKS = 200;

	/** How long to wait for the stack update after the using state ends. */
	private static final int POST_USE_WAIT_TICKS = 20;

	/** Vanilla throw speed, drag and gravity for splash and lingering potions. */
	private static final double POTION_THROW_SPEED = 0.5;
	private static final double POTION_DRAG = 0.99;
	private static final double POTION_GRAVITY = 0.03;

	public enum Mode {
		NORMAL, ATTACK
	}

	private enum Phase {
		IDLE, NEXT, USING, RESTORE
	}

	private static boolean lockUse;

	private Phase phase = Phase.IDLE;
	private Mode mode = Mode.NORMAL;
	private boolean startRequested;
	private List<PotionConfig.Entry> queue = List.of();
	private int refreshSeconds = PotionConfig.DEFAULT_REFRESH_SECONDS;
	private int attackRange = PotionConfig.DEFAULT_ATTACK_RANGE;
	private int attackDelayTicks = PotionConfig.DEFAULT_ATTACK_DELAY_TICKS;
	private boolean targetPlayers = true;
	private boolean targetMobs = true;
	private int instantCount = PotionConfig.DEFAULT_INSTANT_COUNT;
	private int instantThrown;
	private int waitTicks;
	private int nextIndex;
	private LocalPlayer trackedPlayer;
	private int targetHotbar = -1;
	private int sourceSlot = -1;
	private boolean swapped;
	private ItemStack potionBefore = ItemStack.EMPTY;
	private ItemStack hotbarBefore = ItemStack.EMPTY;
	private int initialCount;
	private int useTicks;
	private int postUseTicks;
	private boolean anyStarted;
	private boolean aborted;

	/**
	 * True only while the mod is drinking for the player. The client mixin
	 * checks this so vanilla does not cancel item use when right-click is up.
	 * Splash and lingering potions are used at once, so they never set this.
	 */
	public static boolean shouldLockUse() {
		return lockUse;
	}

	public boolean isActive() {
		return phase != Phase.IDLE || startRequested;
	}

	public void requestStart(Minecraft client, Mode requestedMode) {
		if (phase != Phase.IDLE || startRequested) {
			return;
		}
		if (client.player == null || client.gameMode == null || client.level == null) {
			return;
		}
		// Do not queue a key press made inside a menu or while a container is open.
		if (client.gui.screen() != null) {
			return;
		}
		mode = requestedMode;
		startRequested = true;
	}

	public void tick(Minecraft client) {
		if (startRequested) {
			startRequested = false;
			tryStart(client);
		}

		if (phase == Phase.IDLE) {
			lockUse = false;
			return;
		}

		LocalPlayer player = client.player;
		if (player == null || client.gameMode == null || client.level == null || player != trackedPlayer) {
			// Disconnected, respawned or otherwise replaced: the inventory state is gone.
			reset();
			return;
		}

		switch (phase) {
			case NEXT -> tickNext(client, player);
			case USING -> tickUsing(client, player);
			case RESTORE -> tickRestore(client, player);
			default -> {
			}
		}

		lockUse = phase == Phase.USING;
	}

	private void tryStart(Minecraft client) {
		LocalPlayer player = client.player;
		if (player == null || client.gameMode == null || client.level == null) {
			return;
		}
		if (client.gui.screen() != null || player.containerMenu != player.inventoryMenu) {
			return;
		}
		if (!player.isAlive()) {
			return;
		}
		if (player.isSpectator()) {
			player.sendSystemMessage(Component.translatable("message.potionautouse.spectator"));
			return;
		}
		if (player.isUsingItem()) {
			player.sendSystemMessage(Component.translatable("message.potionautouse.busy"));
			return;
		}

		PotionConfig.LoadResult config = PotionConfig.load();
		if (config.error() != null) {
			player.sendSystemMessage(Component.translatable("message.potionautouse.config_error", config.error()));
			return;
		}

		if (mode == Mode.ATTACK) {
			PotionConfig.Attack attack = config.attack();
			if (attack.entries().isEmpty()) {
				player.sendSystemMessage(Component.translatable("message.potionautouse.no_valid_attack_config"));
				return;
			}
			queue = new ArrayList<>(attack.entries());
			attackRange = attack.range();
			attackDelayTicks = attack.delayTicks();
			targetPlayers = attack.targetPlayers();
			targetMobs = attack.targetMobs();
			instantCount = attack.instantCount();
		} else {
			if (config.entries().isEmpty()) {
				player.sendSystemMessage(Component.translatable("message.potionautouse.no_valid_config"));
				return;
			}
			queue = new ArrayList<>(config.entries());
			refreshSeconds = config.refreshSeconds();
		}

		waitTicks = 0;
		nextIndex = 0;
		instantThrown = 0;
		targetHotbar = player.getInventory().getSelectedSlot();
		trackedPlayer = player;
		anyStarted = false;
		aborted = false;
		phase = Phase.NEXT;
	}

	private void tickNext(Minecraft client, LocalPlayer player) {
		if (!player.isAlive()) {
			reset();
			return;
		}
		if (player.isSpectator()) {
			finishSequence(player);
			return;
		}
		// Pause between potions while a screen is open, then continue when it closes.
		if (client.gui.screen() != null || player.containerMenu != player.inventoryMenu) {
			return;
		}
		if (player.isUsingItem()) {
			// The player started using something else manually. Stop after the current potion.
			finishSequence(player);
			return;
		}

		if (mode == Mode.ATTACK) {
			tickNextAttack(client, player);
			return;
		}

		Inventory inventory = player.getInventory();
		while (nextIndex < queue.size()) {
			PotionConfig.Entry entry = queue.get(nextIndex++);
			if (entry.shouldSkip(player, refreshSeconds)) {
				// Skip while an effect it grants has more time left than the configured limit.
				continue;
			}
			int slot = findSlot(inventory, entry, false);
			if (slot >= 0) {
				beginUse(client, player, entry, slot, null);
				return;
			}
		}

		finishSequence(player);
	}

	private void tickNextAttack(Minecraft client, LocalPlayer player) {
		if (waitTicks > 0) {
			waitTicks--;
			return;
		}

		LivingEntity target = findAttackTarget(player);
		if (target == null) {
			finishSequence(player);
			return;
		}

		Inventory inventory = player.getInventory();
		while (nextIndex < queue.size()) {
			PotionConfig.Entry entry = queue.get(nextIndex);
			int slot = findSlot(inventory, entry, true);
			if (slot >= 0) {
				if (isInstant(entry)) {
					// Instant-effect potions (such as harming) do not stack as an
					// effect, so throw several at the same target before moving on.
					instantThrown++;
					if (instantThrown >= instantCount) {
						instantThrown = 0;
						nextIndex++;
					}
				} else {
					nextIndex++;
				}
				beginUse(client, player, entry, slot, target);
				return;
			}
			// No potion of this type is left; skip it.
			nextIndex++;
			instantThrown = 0;
		}

		finishSequence(player);
	}

	private static boolean isInstant(PotionConfig.Entry entry) {
		return net.minecraft.core.registries.BuiltInRegistries.POTION.get(entry.id())
				.map(holder -> holder.value())
				.map(Potion::getEffects)
				.map(effects -> effects.stream().anyMatch(PotionUseManager::isInstantEffect))
				.orElse(false);
	}

	private static boolean isInstantEffect(MobEffectInstance effect) {
		return effect.getEffect().value().isInstantaneous();
	}

	@Nullable
	private LivingEntity findAttackTarget(LocalPlayer player) {
		double range = attackRange;
		AABB area = player.getBoundingBox().inflate(range, range, range);
		Vec3 eye = player.getEyePosition();
		double rangeSqr = range * range;

		LivingEntity best = null;
		double bestDistance = Double.MAX_VALUE;
		for (LivingEntity candidate : player.level().getEntitiesOfClass(LivingEntity.class, area,
				entity -> isAttackTarget(player, entity))) {
			double distance = eye.distanceToSqr(candidate.getBoundingBox().getCenter());
			if (distance > rangeSqr || distance >= bestDistance) {
				continue;
			}
			if (!player.hasLineOfSight(candidate)) {
				continue;
			}
			bestDistance = distance;
			best = candidate;
		}
		return best;
	}

	private boolean isAttackTarget(LocalPlayer player, LivingEntity entity) {
		if (entity == player || !entity.isAlive() || entity.isSpectator() || entity.isRemoved()) {
			return false;
		}
		if (entity instanceof Player) {
			return targetPlayers;
		}
		return entity instanceof Mob && targetMobs;
	}

	private void beginUse(Minecraft client, LocalPlayer player, PotionConfig.Entry entry, int foundSlot,
			@Nullable LivingEntity target) {
		Inventory inventory = player.getInventory();
		targetHotbar = inventory.getSelectedSlot();

		ItemStack hotbarOriginal = inventory.getItem(targetHotbar).copy();
		boolean didSwap = foundSlot != targetHotbar;

		if (didSwap && !swapWithHotbar(client, player, foundSlot, targetHotbar)) {
			abortSequence(client, player);
			return;
		}

		ItemStack potionStack = inventory.getItem(targetHotbar);
		if (!entry.matches(potionStack, mode == Mode.ATTACK)) {
			LOGGER.warn("Potion type {} was not in hotbar slot {} after swapping it from slot {}", entry.id(), targetHotbar, foundSlot);
			if (didSwap) {
				swapWithHotbar(client, player, foundSlot, targetHotbar);
			}
			return;
		}

		sourceSlot = foundSlot;
		swapped = didSwap;
		hotbarBefore = hotbarOriginal;
		potionBefore = potionStack.copy();
		initialCount = potionStack.getCount();
		useTicks = 0;
		postUseTicks = 0;
		anyStarted = true;

		// Aim at the target for the throw, then turn back at once so the camera
		// does not move. The rotation packet goes out before the use packet.
		float originalYaw = player.getYRot();
		float originalPitch = player.getXRot();
		boolean aimed = mode == Mode.ATTACK && target != null;
		if (aimed) {
			float[] aim = computeAim(player, target);
			player.setYRot(aim[0]);
			player.setXRot(aim[1]);
			sendRotation(player);
		}

		// Same call vanilla makes when the use key is pressed. It swaps the item in
		// the main hand for the prediction result and sends the use packet.
		InteractionResult result = client.gameMode.useItem(player, InteractionHand.MAIN_HAND);

		if (aimed) {
			player.setYRot(originalYaw);
			player.setXRot(originalPitch);
			sendRotation(player);
		}

		if (player.isUsingItem()) {
			// A normal potion is being drunk over time.
			phase = Phase.USING;
			return;
		}

		if (result.consumesAction()) {
			// Splash and lingering potions are thrown at once. The stack was already
			// reduced by the client prediction, so the swap can be put back next tick.
			phase = Phase.RESTORE;
			return;
		}

		LOGGER.warn("Could not use {} (it may be on cooldown or not usable)", entry.id());
		phase = Phase.RESTORE;
	}

	private static void sendRotation(LocalPlayer player) {
		if (player.connection == null) {
			return;
		}
		player.connection.send(new ServerboundMovePlayerPacket.Rot(
				player.getYRot(), player.getXRot(), player.onGround(), player.horizontalCollision));
	}

	/**
	 * Computes the yaw and pitch needed to throw a potion at the target's center.
	 * The pitch is found by simulating the vanilla potion flight, so throws land
	 * at the target even over a long distance.
	 */
	private static float[] computeAim(LocalPlayer player, LivingEntity target) {
		Vec3 eye = player.getEyePosition();
		Vec3 goal = target.getBoundingBox().getCenter();
		double dx = goal.x - eye.x;
		double dy = goal.y - eye.y;
		double dz = goal.z - eye.z;
		double horizontal = Math.sqrt(dx * dx + dz * dz);

		float yaw = horizontal < 1.0E-4
				? player.getYRot()
				: (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
		float pitch = solvePitch(horizontal, dy);
		return new float[]{yaw, pitch};
	}

	private static float solvePitch(double distance, double height) {
		if (distance < 1.0E-4) {
			return height >= 0 ? -90.0F : 90.0F;
		}

		double bestPitch = 0.0;
		double bestError = Double.MAX_VALUE;
		for (double pitch = -60.0; pitch <= 60.0; pitch += 0.25) {
			double radians = Math.toRadians(pitch);
			double horizontalSpeed = Math.cos(radians) * POTION_THROW_SPEED;
			double verticalSpeed = -Math.sin(radians) * POTION_THROW_SPEED;
			double x = 0.0;
			double y = 0.0;
			double error = Double.MAX_VALUE;

			for (int tick = 0; tick < 200; tick++) {
				double nextX = x + horizontalSpeed;
				double nextY = y + verticalSpeed;
				if (nextX >= distance) {
					// Interpolate the height where the potion crosses the target distance.
					double fraction = (distance - x) / Math.max(1.0E-6, horizontalSpeed);
					double crossingY = y + verticalSpeed * fraction;
					error = Math.abs(crossingY - height);
					break;
				}
				x = nextX;
				y = nextY;
				horizontalSpeed *= POTION_DRAG;
				verticalSpeed = verticalSpeed * POTION_DRAG - POTION_GRAVITY;
			}

			if (error < bestError) {
				bestError = error;
				bestPitch = pitch;
			}
		}
		return (float) bestPitch;
	}

	private void tickUsing(Minecraft client, LocalPlayer player) {
		useTicks++;
		Inventory inventory = player.getInventory();

		if (!player.isAlive()) {
			// Death drops the inventory; swapping slots now would fight the respawn logic.
			reset();
			return;
		}

		if (inventory.getSelectedSlot() != targetHotbar) {
			// The player changed the held slot manually. Cancel and put the items back.
			LOGGER.info("Selected slot changed during potion use; stopping");
			if (player.isUsingItem()) {
				client.gameMode.releaseUsingItem(player);
			}
			phase = Phase.RESTORE;
			return;
		}

		ItemStack current = inventory.getItem(targetHotbar);
		boolean using = player.isUsingItem();
		boolean stackChanged = current.isEmpty()
				|| !ItemStack.isSameItemSameComponents(current, potionBefore)
				|| current.getCount() < initialCount;

		if (!using) {
			if (stackChanged) {
				phase = Phase.RESTORE;
				return;
			}

			// The server has finished using the item, but the stack update has not
			// arrived yet (or the potion was not consumed, as in creative mode).
			if (++postUseTicks >= POST_USE_WAIT_TICKS) {
				phase = Phase.RESTORE;
			}
			return;
		}

		postUseTicks = 0;
		if (useTicks >= USE_TIMEOUT_TICKS) {
			LOGGER.warn("Timed out while waiting for {} to finish drinking; releasing it", potionBefore.getHoverName().getString());
			client.gameMode.releaseUsingItem(player);
			phase = Phase.RESTORE;
		}
	}

	private void tickRestore(Minecraft client, LocalPlayer player) {
		if (!player.isAlive()) {
			reset();
			return;
		}
		// Inventory swaps are only safe while the player inventory is the active menu.
		// If a screen or another container is open, wait for the player to close it.
		if (client.gui.screen() != null || player.containerMenu != player.inventoryMenu) {
			return;
		}

		if (swapped) {
			Inventory inventory = player.getInventory();
			ItemStack sourceNow = inventory.getItem(sourceSlot);
			ItemStack hotbarNow = inventory.getItem(targetHotbar);

			if (!sameStack(sourceNow, hotbarBefore) || !isPotionRemainder(hotbarNow)) {
				LOGGER.warn("Inventory changed during potion use; not swapping slots {} and {} back", sourceSlot, targetHotbar);
				aborted = true;
				player.sendSystemMessage(Component.translatable("message.potionautouse.inventory_changed"));
			} else {
				if (!swapWithHotbar(client, player, sourceSlot, targetHotbar)) {
					aborted = true;
				}
			}
		}

		// Clear per-potion state and move on to the next configured potion type.
		sourceSlot = -1;
		swapped = false;
		potionBefore = ItemStack.EMPTY;
		hotbarBefore = ItemStack.EMPTY;
		initialCount = 0;
		waitTicks = mode == Mode.ATTACK ? attackDelayTicks : 0;
		phase = Phase.NEXT;
	}

	private boolean isPotionRemainder(ItemStack stack) {
		if (stack.isEmpty()) {
			return true;
		}
		// The count may stay the same in creative mode, where potions are not used up.
		return ItemStack.isSameItemSameComponents(stack, potionBefore) && stack.getCount() <= initialCount;
	}

	private static boolean sameStack(ItemStack first, ItemStack second) {
		if (first.isEmpty() || second.isEmpty()) {
			return first.isEmpty() && second.isEmpty();
		}
		return first.getCount() == second.getCount() && ItemStack.isSameItemSameComponents(first, second);
	}

	private static int findSlot(Inventory inventory, PotionConfig.Entry entry, boolean throwableOnly) {
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			if (entry.matches(inventory.getItem(slot), throwableOnly)) {
				return slot;
			}
		}
		return -1;
	}

	/**
	 * Swaps an inventory slot (0-35) with a hotbar slot (0-8) using the same
	 * container action as pressing a number key over a slot in the inventory.
	 */
	private static boolean swapWithHotbar(Minecraft client, LocalPlayer player, int inventorySlot, int hotbarIndex) {
		if (hotbarIndex < 0 || hotbarIndex > 8) {
			return false;
		}
		if (player.containerMenu != player.inventoryMenu) {
			return false;
		}

		InventoryMenu menu = player.inventoryMenu;
		int menuSlot = inventorySlot < 9
				? InventoryMenu.USE_ROW_SLOT_START + inventorySlot
				: inventorySlot;
		client.gameMode.handleContainerInput(menu.containerId, menuSlot, hotbarIndex, ContainerInput.SWAP, player);
		return true;
	}

	private void finishSequence(LocalPlayer player) {
		boolean nothingStarted = !anyStarted;
		boolean wasAborted = aborted;
		Mode finishedMode = mode;
		reset();

		if (nothingStarted) {
			String key = finishedMode == Mode.ATTACK
					? "message.potionautouse.no_target"
					: "message.potionautouse.no_matching";
			player.sendSystemMessage(Component.translatable(key));
		} else if (!wasAborted) {
			player.sendOverlayMessage(Component.translatable("message.potionautouse.done"));
		}
	}

	private void abortSequence(Minecraft client, LocalPlayer player) {
		if (player != null && player.isUsingItem()) {
			client.gameMode.releaseUsingItem(player);
		}
		aborted = true;
		player.sendSystemMessage(Component.translatable("message.potionautouse.inventory_changed"));
		reset();
	}

	private void reset() {
		phase = Phase.IDLE;
		mode = Mode.NORMAL;
		queue = List.of();
		refreshSeconds = PotionConfig.DEFAULT_REFRESH_SECONDS;
		attackRange = PotionConfig.DEFAULT_ATTACK_RANGE;
		attackDelayTicks = PotionConfig.DEFAULT_ATTACK_DELAY_TICKS;
		targetPlayers = true;
		targetMobs = true;
		instantCount = PotionConfig.DEFAULT_INSTANT_COUNT;
		instantThrown = 0;
		waitTicks = 0;
		nextIndex = 0;
		trackedPlayer = null;
		targetHotbar = -1;
		sourceSlot = -1;
		swapped = false;
		potionBefore = ItemStack.EMPTY;
		hotbarBefore = ItemStack.EMPTY;
		initialCount = 0;
		useTicks = 0;
		postUseTicks = 0;
		anyStarted = false;
		aborted = false;
		lockUse = false;
	}
}

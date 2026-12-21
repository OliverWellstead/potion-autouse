package dev.potionautouse;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * In-game editor for the preconfigured potion list.
 *
 * <p>The normal mode edits the drink list and the refresh limit. The attack
 * mode edits the list of harmful potions that are thrown at other players or
 * mobs, plus its range, delay and target settings.</p>
 *
 * <p>Edits are kept in memory until Save is pressed. Cancel and Escape close
 * the screen without writing the config file.</p>
 */
public final class PotionConfigScreen extends PotionMenuScreen {
	private static final Logger LOGGER = LoggerFactory.getLogger(PotionAutoUseClient.MOD_ID);

	private final boolean attackMode;
	private final List<Identifier> entries = new ArrayList<>();
	private int refreshSeconds = PotionConfig.DEFAULT_REFRESH_SECONDS;
	private int attackRange = PotionConfig.DEFAULT_ATTACK_RANGE;
	private int attackDelayTicks = PotionConfig.DEFAULT_ATTACK_DELAY_TICKS;
	private boolean targetPlayers = true;
	private boolean targetMobs = true;
	private int instantCount = PotionConfig.DEFAULT_INSTANT_COUNT;
	private int page;
	@Nullable
	private Component errorMessage;

	public PotionConfigScreen() {
		this(false);
	}

	public PotionConfigScreen(boolean attackMode) {
		super(Component.translatable(attackMode
				? "screen.potionautouse.attack_title"
				: "screen.potionautouse.config_title"));
		this.attackMode = attackMode;

		PotionConfig.LoadResult result = PotionConfig.load();
		if (result.error() != null) {
			errorMessage = Component.translatable("screen.potionautouse.config_error");
		}
		refreshSeconds = result.refreshSeconds();
		PotionConfig.Attack attack = result.attack();
		attackRange = attack.range();
		attackDelayTicks = attack.delayTicks();
		targetPlayers = attack.targetPlayers();
		targetMobs = attack.targetMobs();
		instantCount = attack.instantCount();
		for (PotionConfig.Entry entry : attackMode ? attack.entries() : result.entries()) {
			entries.add(entry.id());
		}
	}

	@Override
	protected void init() {
		if (attackMode) {
			initAttackSettings();
		} else {
			initNormalSettings();
		}

		if (errorMessage != null) {
			int errorY = attackMode ? 112 : 66;
			addCenteredText(errorMessage.copy().withStyle(ChatFormatting.RED), listLeft, errorY, listWidth, 2);
		}

		int pages = pageCount(entries.size());
		page = clampPage(page, entries.size());

		if (entries.isEmpty()) {
			addCenteredText(
					Component.translatable(attackMode ? "screen.potionautouse.attack_empty" : "screen.potionautouse.empty")
							.withStyle(ChatFormatting.GRAY),
					listLeft,
					listStartY + 20,
					listWidth,
					2
			);
		} else {
			int first = page * pageSize;
			int last = Math.min(entries.size(), first + pageSize);
			for (int index = first; index < last; index++) {
				addEntryRow(index, index - first);
			}
		}

		addPageControls(page, pages, () -> {
			page--;
			rebuildWidgets();
		}, () -> {
			page++;
			rebuildWidgets();
		});

		addActionButtons();
	}

	private void initNormalSettings() {
		computeListLayout(errorMessage == null ? 68 : 88);
		addHeader(Component.translatable("screen.potionautouse.config_help"));

		int refreshWidth = 56;
		int refreshX = listLeft + listWidth - refreshWidth;
		addLeftText(
				Component.translatable("screen.potionautouse.refresh_label").withStyle(ChatFormatting.GRAY),
				listLeft,
				44,
				Math.max(60, listWidth - refreshWidth - GAP),
				2
		);
		addNumberField(refreshX, 40, refreshWidth, 4, String.valueOf(refreshSeconds), value -> {
			refreshSeconds = PotionConfig.clampRefreshSeconds(value);
		}, Component.translatable("screen.potionautouse.refresh_field"));
	}

	private void initAttackSettings() {
		computeListLayout(errorMessage == null ? 112 : 134);
		addHeader(Component.translatable("screen.potionautouse.attack_help"));

		// Row 1: range and throw delay.
		int rangeLabelWidth = 80;
		int fieldWidth = 40;
		addLeftText(
				Component.translatable("screen.potionautouse.attack_range_label").withStyle(ChatFormatting.GRAY),
				listLeft,
				46,
				rangeLabelWidth,
				1
		);
		addNumberField(listLeft + rangeLabelWidth, 40, fieldWidth, 2,
				String.valueOf(attackRange), value -> {
					attackRange = PotionConfig.clampAttackRange(value);
				}, Component.translatable("screen.potionautouse.attack_range_field"));

		int delayLabelX = listLeft + rangeLabelWidth + fieldWidth + 12;
		int delayLabelWidth = Math.max(70, listWidth - (delayLabelX - listLeft) - fieldWidth);
		addLeftText(
				Component.translatable("screen.potionautouse.attack_delay_label").withStyle(ChatFormatting.GRAY),
				delayLabelX,
				46,
				delayLabelWidth,
				1
			);
		addNumberField(listLeft + listWidth - fieldWidth, 40, fieldWidth, 3,
				String.valueOf(attackDelayTicks), value -> {
					attackDelayTicks = PotionConfig.clampAttackDelay(value);
				}, Component.translatable("screen.potionautouse.attack_delay_field"));

		// Row 2: target toggles.
		int toggleWidth = Math.max(80, (listWidth - GAP) / 2);
		addButton(targetToggleLabel("screen.potionautouse.attack_target_players", targetPlayers),
				listLeft, 64, toggleWidth, b -> {
					targetPlayers = !targetPlayers;
					rebuildWidgets();
				}, null);
		addButton(targetToggleLabel("screen.potionautouse.attack_target_mobs", targetMobs),
				listLeft + listWidth - toggleWidth, 64, toggleWidth, b -> {
					targetMobs = !targetMobs;
					rebuildWidgets();
				}, null);

		// Row 3: instant potion count.
		addLeftText(
				Component.translatable("screen.potionautouse.attack_instant_label").withStyle(ChatFormatting.GRAY),
				listLeft,
				94,
				Math.max(60, listWidth - fieldWidth - GAP),
				1
		);
		addNumberField(listLeft + listWidth - fieldWidth, 88, fieldWidth, 2,
				String.valueOf(instantCount), value -> {
					instantCount = PotionConfig.clampInstantCount(value);
				}, Component.translatable("screen.potionautouse.attack_instant_field"));
	}

	private static Component targetToggleLabel(String key, boolean enabled) {
		return Component.translatable(key, Component.translatable(enabled
				? "screen.potionautouse.on"
				: "screen.potionautouse.off"));
	}

	private void addNumberField(int x, int y, int width, int maxLength, String initialValue,
			java.util.function.IntConsumer onValue, Component narration) {
		EditBox box = new EditBox(this.font, x, y, width, ROW_HEIGHT, narration);
		box.setMaxLength(maxLength);
		box.setValue(initialValue);
		box.setResponder(text -> {
			String digits = text.replaceAll("[^0-9]", "");
			if (digits.length() > maxLength) {
				digits = digits.substring(0, maxLength);
			}
			if (!digits.equals(text)) {
				box.setValue(digits);
				return;
			}
			onValue.accept(digits.isEmpty() ? 0 : Integer.parseInt(digits));
		});
		this.addRenderableWidget(box);
	}

	private void addEntryRow(int index, int row) {
		int y = listStartY + row * (ROW_HEIGHT + ROW_GAP);
		int labelWidth = Math.max(30, listWidth - 3 * (SMALL_BUTTON + GAP));

		Identifier id = entries.get(index);
		Button label = addIconButton(potionStack(id), entryLabel(potionName(id), id), listLeft, y, labelWidth, b -> {
		}, null, false);
		label.active = false;

		int smallX = listLeft + labelWidth + GAP;

		Button up = addButton(Component.literal("\u2191"), smallX, y, SMALL_BUTTON, b -> move(index, -1),
				Component.translatable("screen.potionautouse.move_up"));
		up.active = index > 0;
		smallX += SMALL_BUTTON + GAP;

		Button down = addButton(Component.literal("\u2193"), smallX, y, SMALL_BUTTON, b -> move(index, 1),
				Component.translatable("screen.potionautouse.move_down"));
		down.active = index + 1 < entries.size();
		smallX += SMALL_BUTTON + GAP;

		addButton(Component.literal("X"), smallX, y, SMALL_BUTTON, b -> remove(index),
				Component.translatable("screen.potionautouse.remove"));
	}

	private void addActionButtons() {
		int actionY = height - 26;
		int cancelWidth = 62;
		int saveWidth = 62;
		int cancelX = width - MARGIN - cancelWidth;
		int saveX = cancelX - GAP - saveWidth;

		addButton(Component.translatable("screen.potionautouse.save"), saveX, actionY, saveWidth, b -> saveAndClose(), null);
		addButton(Component.translatable("screen.potionautouse.cancel"), cancelX, actionY, cancelWidth,
				b -> minecraft.gui.setScreen(null), null);

		int leftArea = saveX - GAP - MARGIN;
		if (attackMode) {
			int addWidth = Math.max(60, Math.min(120, leftArea));
			addButton(Component.translatable("screen.potionautouse.add_potion"), MARGIN, actionY, addWidth,
					b -> openPicker(), null);
		} else {
			int buttonWidth = Math.max(56, (leftArea - GAP) / 2);
			addButton(Component.translatable("screen.potionautouse.add_potion"), MARGIN, actionY, buttonWidth,
					b -> openPicker(), null);
			addButton(Component.translatable("screen.potionautouse.attack_button"), MARGIN + buttonWidth + GAP,
					actionY, buttonWidth, b -> minecraft.gui.setScreen(new PotionConfigScreen(true)),
					Component.translatable("screen.potionautouse.attack_button_tooltip"));
		}
	}

	private void move(int index, int direction) {
		int target = index + direction;
		if (target < 0 || target >= entries.size()) {
			return;
		}

		Collections.swap(entries, index, target);

		// Follow the moved row if it crossed a page boundary.
		if (target < page * pageSize) {
			page--;
		} else if (target >= (page + 1) * pageSize) {
			page++;
		}

		rebuildWidgets();
	}

	private void remove(int index) {
		if (index < 0 || index >= entries.size()) {
			return;
		}
		entries.remove(index);
		rebuildWidgets();
	}

	private void openPicker() {
		minecraft.gui.setScreen(new PotionPickerScreen(this, List.copyOf(entries), attackMode));
	}

	/**
	 * Called by the picker screen. The new potion goes at the end of the list.
	 */
	void addPotion(Identifier id) {
		if (!entries.contains(id)) {
			entries.add(id);
			page = Integer.MAX_VALUE;
		}
	}

	private void saveAndClose() {
		try {
			// The other mode's values are not edited on this screen, so keep them as they are on disk.
			PotionConfig.LoadResult current = PotionConfig.load();
			if (current.error() != null) {
				current = new PotionConfig.LoadResult(List.of(), PotionConfig.DEFAULT_REFRESH_SECONDS,
						new PotionConfig.Attack(List.of(), PotionConfig.DEFAULT_ATTACK_RANGE,
								PotionConfig.DEFAULT_ATTACK_DELAY_TICKS, true, true,
								PotionConfig.DEFAULT_INSTANT_COUNT),
						current.error(), List.of());
			}

			List<Identifier> normalIds;
			int normalRefresh;
			List<Identifier> attackIds;
			int range;
			int delay;
			boolean players;
			boolean mobs;
			int instant;
			if (attackMode) {
				normalIds = idsOf(current.entries());
				normalRefresh = current.refreshSeconds();
				attackIds = List.copyOf(entries);
				range = attackRange;
				delay = attackDelayTicks;
				players = targetPlayers;
				mobs = targetMobs;
				instant = instantCount;
			} else {
				normalIds = List.copyOf(entries);
				normalRefresh = refreshSeconds;
				PotionConfig.Attack attack = current.attack();
				attackIds = idsOf(attack.entries());
				range = attack.range();
				delay = attack.delayTicks();
				players = attack.targetPlayers();
				mobs = attack.targetMobs();
				instant = attack.instantCount();
			}

			PotionConfig.save(normalIds, normalRefresh, attackIds, range, delay, players, mobs, instant);
			if (minecraft.player != null) {
				minecraft.player.sendOverlayMessage(Component.translatable("screen.potionautouse.saved"));
			}
			minecraft.gui.setScreen(null);
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Could not save potion config", e);
			String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
			errorMessage = Component.translatable("screen.potionautouse.save_failed", message);
			rebuildWidgets();
		}
	}

	private static List<Identifier> idsOf(List<PotionConfig.Entry> list) {
		List<Identifier> ids = new ArrayList<>(list.size());
		for (PotionConfig.Entry entry : list) {
			ids.add(entry.id());
		}
		return ids;
	}
}

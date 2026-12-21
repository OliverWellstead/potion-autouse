package dev.potionautouse;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.item.alchemy.Potion;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Lists every potion type that has an effect. Configured types stay in the list
 * and gray out. Clicking a type adds it to the config and grays it out here;
 * use Back to return to the config screen.
 */
public final class PotionPickerScreen extends PotionMenuScreen {
	private final PotionConfigScreen parent;
	private final boolean harmfulOnly;
	private final List<PickerEntry> available = new ArrayList<>();
	private final Set<Identifier> selected;
	private int page;

	private record PickerEntry(Identifier id, Component name, String sortKey) {
	}

	public PotionPickerScreen(PotionConfigScreen parent, List<Identifier> configured, boolean harmfulOnly) {
		super(Component.translatable(harmfulOnly
				? "screen.potionautouse.picker_title_attack"
				: "screen.potionautouse.picker_title"));
		this.parent = parent;
		this.harmfulOnly = harmfulOnly;

		selected = new HashSet<>(configured);
		for (Identifier id : BuiltInRegistries.POTION.keySet()) {
			// List base types only. The base type covers long_ and strong_ variants.
			if (PotionConfig.isVariant(id)) {
				continue;
			}

			Optional<Holder.Reference<Potion>> holder = BuiltInRegistries.POTION.get(id);
			if (holder.isEmpty() || holder.get().value().getEffects().isEmpty()) {
				// Skip water, awkward, mundane and thick types: they have no effect.
				continue;
			}
			if (harmfulOnly && !isHarmful(holder.get().value())) {
				continue;
			}

			Component name = potionName(id);
			available.add(new PickerEntry(id, name, name.getString().toLowerCase(Locale.ROOT) + "|" + id));
		}

		available.sort(Comparator.comparing(PickerEntry::sortKey));
	}

	private static boolean isHarmful(Potion potion) {
		return potion.getEffects().stream()
				.anyMatch(effect -> effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL);
	}

	@Override
	protected void init() {
		computeListLayout(42);
		addHeader(Component.translatable(harmfulOnly
				? "screen.potionautouse.picker_help_attack"
				: "screen.potionautouse.picker_help"));

		int pages = pageCount(available.size());
		page = clampPage(page, available.size());

		if (available.isEmpty()) {
			addCenteredText(
					Component.translatable("screen.potionautouse.picker_empty").withStyle(ChatFormatting.GRAY),
					listLeft,
					listStartY + 20,
					listWidth,
					2
			);
		} else {
			int first = page * pageSize;
			int last = Math.min(available.size(), first + pageSize);
			for (int index = first; index < last; index++) {
				PickerEntry entry = available.get(index);
				int y = listStartY + (index - first) * (ROW_HEIGHT + ROW_GAP);
				boolean alreadySelected = selected.contains(entry.id());
				Button button = addIconButton(
						potionStack(entry.id()),
						entryLabel(entry.name(), entry.id()),
						listLeft,
						y,
						listWidth,
						b -> choose(entry.id()),
						alreadySelected ? null : Component.translatable("screen.potionautouse.add_tooltip"),
						alreadySelected
				);
				button.active = !alreadySelected;
			}
		}

		addPageControls(page, pages, () -> {
			page--;
			rebuildWidgets();
		}, () -> {
			page++;
			rebuildWidgets();
		});

		int backWidth = 100;
		addButton(Component.translatable("screen.potionautouse.back"), (width - backWidth) / 2, height - 26, backWidth,
				b -> minecraft.gui.setScreen(parent), null);
	}

	private void choose(Identifier id) {
		if (!selected.add(id)) {
			return;
		}
		parent.addPotion(id);
		rebuildWidgets();
	}
}

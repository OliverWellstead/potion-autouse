package dev.potionautouse;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import org.jetbrains.annotations.Nullable;

/**
 * Shared layout helpers for the paginated config screens. The screens use only
 * vanilla widgets, so they follow the current Minecraft UI style and input
 * handling without any extra drawing code.
 */
abstract class PotionMenuScreen extends Screen {
	protected static final int ROW_HEIGHT = 20;
	protected static final int ROW_GAP = 2;
	protected static final int GAP = 4;
	protected static final int MARGIN = 8;
	protected static final int SMALL_BUTTON = 22;
	protected static final int PAGE_BUTTON = 60;
	protected static final int PAGE_LABEL = 64;

	protected int listLeft;
	protected int listWidth;
	protected int listStartY;
	protected int pageY;
	protected int pageSize = 1;

	protected PotionMenuScreen(Component title) {
		super(title);
	}

	/**
	 * Computes the list box and the number of rows that fit on one page.
	 */
	protected void computeListLayout(int startY) {
		this.listWidth = Math.min(360, Math.max(160, this.width - 16));
		this.listLeft = Math.max(0, (this.width - this.listWidth) / 2);
		this.listStartY = startY;
		this.pageY = this.height - 50;
		int listEndY = this.pageY - 4;
		this.pageSize = Math.max(1, (listEndY - startY + ROW_GAP) / (ROW_HEIGHT + ROW_GAP));
	}

	protected int pageCount(int itemCount) {
		return Math.max(1, (itemCount + pageSize - 1) / pageSize);
	}

	protected int clampPage(int page, int itemCount) {
		return Math.max(0, Math.min(page, pageCount(itemCount) - 1));
	}

	protected void addHeader(Component help) {
		addCenteredText(this.title.copy().withStyle(ChatFormatting.GOLD), listLeft, 6, listWidth, 1);
		addCenteredText(help.copy().withStyle(ChatFormatting.GRAY), listLeft, 20, listWidth, 2);
	}

	protected void addCenteredText(Component text, int x, int y, int width, int maxRows) {
		MultiLineTextWidget widget = new MultiLineTextWidget(width, Math.max(9, this.font.lineHeight * maxRows), text, this.font);
		widget.setMaxWidth(width);
		widget.setMaxRows(maxRows);
		widget.setCentered(true);
		widget.setX(x);
		widget.setY(y);
		this.addRenderableWidget(widget);
	}

	protected void addLeftText(Component text, int x, int y, int width, int maxRows) {
		MultiLineTextWidget widget = new MultiLineTextWidget(width, Math.max(9, this.font.lineHeight * maxRows), text, this.font);
		widget.setMaxWidth(width);
		widget.setMaxRows(maxRows);
		widget.setX(x);
		widget.setY(y);
		this.addRenderableWidget(widget);
	}

	protected Button addButton(Component label, int x, int y, int width, Button.OnPress onPress, @Nullable Component tooltip) {
		Button.Builder<?> builder = Button.builder(label, onPress).bounds(x, y, width, ROW_HEIGHT);
		if (tooltip != null) {
			builder.tooltip(tooltip);
		}
		return this.addRenderableWidget(builder.build());
	}

	protected Button addIconButton(ItemStack icon, Component label, int x, int y, int width, Button.OnPress onPress, @Nullable Component tooltip, boolean grayedOut) {
		IconButton button = new IconButton(x, y, width, ROW_HEIGHT, label, icon, onPress, tooltip == null ? null : Tooltip.create(tooltip), grayedOut);
		return this.addRenderableWidget(button);
	}

	protected void addPageControls(int page, int pages, Runnable onPrevious, Runnable onNext) {
		int groupWidth = PAGE_BUTTON + GAP + PAGE_LABEL + GAP + PAGE_BUTTON;
		int x = Math.max(4, (this.width - groupWidth) / 2);

		Button previous = addButton(Component.translatable("screen.potionautouse.prev"), x, pageY, PAGE_BUTTON, b -> onPrevious.run(), null);
		previous.active = page > 0;

		addCenteredText(
				Component.translatable("screen.potionautouse.page", page + 1, pages).withStyle(ChatFormatting.GRAY),
				x + PAGE_BUTTON + GAP,
				pageY + 5,
				PAGE_LABEL,
				1
		);

		Button next = addButton(
				Component.translatable("screen.potionautouse.next"),
				x + PAGE_BUTTON + GAP + PAGE_LABEL + GAP,
				pageY,
				PAGE_BUTTON,
				b -> onNext.run(),
				null
		);
		next.active = page + 1 < pages;
	}

	protected static Component entryLabel(Component name, Identifier id) {
		return name.copy().append(Component.literal(" (" + id + ")").withStyle(ChatFormatting.GRAY));
	}

	/**
	 * Builds the potion item stack that is used as the icon for a base potion type.
	 */
	protected static ItemStack potionStack(Identifier id) {
		return BuiltInRegistries.POTION.get(id)
				.map(holder -> PotionContents.createItemStack(Items.POTION, holder))
				.orElse(ItemStack.EMPTY);
	}

	/**
	 * Finds the friendly item name for a base potion type, or falls back to the raw id.
	 */
	protected static Component potionName(Identifier id) {
		ItemStack stack = potionStack(id);
		return stack.isEmpty() ? Component.literal(id.toString()) : stack.getHoverName();
	}

	/**
	 * A vanilla-style button that shows a 16x16 item icon on the left and a
	 * scrolling label in the remaining space.
	 */
	private static final class IconButton extends Button {
		private static final int ICON_X = 2;
		private static final int ICON_Y = 2;
		private static final int LABEL_INSET = 22;

		private static final int DISABLED_ICON_TINT = 0xA8A0A0A0;

		private final ItemStack icon;
		private final boolean grayedOut;

		private IconButton(int x, int y, int width, int height, Component message, ItemStack icon, OnPress onPress, @Nullable Tooltip tooltip, boolean grayedOut) {
			super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
			this.icon = icon;
			this.grayedOut = grayedOut;
			if (tooltip != null) {
				setTooltip(tooltip);
			}
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics) {
			extractDefaultSprite(graphics);
			int iconX = getX() + ICON_X;
			int iconY = getY() + ICON_Y;
			graphics.item(icon, iconX, iconY);
			if (grayedOut) {
				graphics.fill(iconX, iconY, iconX + 16, iconY + 16, DISABLED_ICON_TINT);
			}
			ActiveTextCollector collector = graphics.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE);
			collector.acceptScrollingWithDefaultCenter(
					getMessage(),
					getX() + LABEL_INSET,
					getX() + getWidth() - 2,
					getY(),
					getY() + getHeight()
			);
		}
	}
}

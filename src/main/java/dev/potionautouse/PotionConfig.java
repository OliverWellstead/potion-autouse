package dev.potionautouse;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Reads the configured potion type lists and settings from
 * {@code config/potionautouse.json}.
 *
 * <p>Each entry is a base potion type such as {@code minecraft:swiftness}. That
 * one entry matches every variant of the type: normal, splash and lingering
 * items, and the base, {@code long_} and {@code strong_} potion strengths.</p>
 */
public final class PotionConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger(PotionAutoUseClient.MOD_ID);
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static final List<String> DEFAULT_POTIONS = List.of(
			"minecraft:fire_resistance",
			"minecraft:water_breathing",
			"minecraft:night_vision",
			"minecraft:swiftness",
			"minecraft:strength",
			"minecraft:regeneration",
			"minecraft:healing"
	);

	private static final List<String> DEFAULT_ATTACK_POTIONS = List.of(
			"minecraft:harming",
			"minecraft:slowness",
			"minecraft:weakness",
			"minecraft:poison"
	);

	/** Default time in seconds: use a potion again when its effect has this much time or less left. */
	public static final int DEFAULT_REFRESH_SECONDS = 10;
	public static final int MAX_REFRESH_SECONDS = 3600;

	public static final int DEFAULT_ATTACK_RANGE = 16;
	public static final int MAX_ATTACK_RANGE = 32;
	public static final int DEFAULT_ATTACK_DELAY_TICKS = 10;
	public static final int MAX_ATTACK_DELAY_TICKS = 100;
	/** How many instant-effect potions (such as harming) to throw at one target. */
	public static final int DEFAULT_INSTANT_COUNT = 3;
	public static final int MAX_INSTANT_COUNT = 16;

	private static LoadResult cachedResult;
	private static long cachedModified = Long.MIN_VALUE;
	private static long cachedSize = Long.MIN_VALUE;

	private PotionConfig() {
	}

	public record Entry(Identifier id) {
		public boolean matches(ItemStack stack) {
			return matches(stack, false);
		}

		/**
		 * True if the stack is a potion of this type. When {@code throwableOnly}
		 * is true, normal drinkable potions do not match: only splash and
		 * lingering potions do.
		 */
		public boolean matches(ItemStack stack, boolean throwableOnly) {
			if (stack.isEmpty() || !isPotionItem(stack.getItem())) {
				return false;
			}
			if (throwableOnly && stack.getItem() == Items.POTION) {
				return false;
			}

			PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
			return contents != null
					&& contents.potion().map(holder -> isInFamily(holder.value(), id)).orElse(false);
		}

		/**
		 * True if this potion type must be skipped because one of its effects is
		 * active and still has more than {@code refreshSeconds} seconds left. With
		 * {@code refreshSeconds} at 0, any active effect skips the potion. An
		 * infinite effect always skips the potion.
		 */
		public boolean shouldSkip(LocalPlayer player, int refreshSeconds) {
			Optional<Holder.Reference<Potion>> potion = BuiltInRegistries.POTION.get(id);
			if (potion.isEmpty()) {
				return false;
			}

			int thresholdTicks = refreshSeconds * 20;
			for (MobEffectInstance effect : potion.get().value().getEffects()) {
				MobEffectInstance active = player.getEffect(effect.getEffect());
				if (active == null) {
					continue;
				}
				if (active.isInfiniteDuration() || active.getDuration() > thresholdTicks) {
					return true;
				}
			}
			return false;
		}
	}

	/**
	 * Settings for the second keybind that throws harmful potions at other
	 * players or mobs.
	 */
	public record Attack(List<Entry> entries, int range, int delayTicks, boolean targetPlayers, boolean targetMobs,
			int instantCount) {
	}

	public record LoadResult(List<Entry> entries, int refreshSeconds, Attack attack, @Nullable String error, List<String> problems) {
	}

	public static synchronized LoadResult load() {
		Path path = configPath();

		try {
			if (!Files.exists(path)) {
				writeDefault(path);
			}

			long modified = Files.getLastModifiedTime(path).toMillis();
			long size = Files.size(path);
			if (cachedResult != null && modified == cachedModified && size == cachedSize) {
				return cachedResult;
			}

			LoadResult result = parse(path);
			cachedResult = result;
			cachedModified = modified;
			cachedSize = size;

			if (result.error() != null) {
				LOGGER.error("Could not load {}: {}", path, result.error());
			}
			for (String problem : result.problems()) {
				LOGGER.warn("Config {}: {}", path, problem);
			}
			return result;
		} catch (IOException | RuntimeException e) {
			String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
			LOGGER.error("Could not read {}", path, e);
			return new LoadResult(List.of(), DEFAULT_REFRESH_SECONDS, defaultAttack(), message, List.of());
		}
	}

	private static Path configPath() {
		return FabricLoader.getInstance().getConfigDir().resolve("potionautouse.json");
	}

	/**
	 * Replaces the whole config with the given values and clears the load cache.
	 */
	public static synchronized void save(
			List<Identifier> potions,
			int refreshSeconds,
			List<Identifier> attackPotions,
			int attackRange,
			int attackDelayTicks,
			boolean targetPlayers,
			boolean targetMobs,
			int instantCount
	) throws IOException {
		Path path = configPath();
		List<String> ids = new ArrayList<>(potions.size());
		for (Identifier id : potions) {
			ids.add(familyOf(id).toString());
		}
		List<String> attackIds = new ArrayList<>(attackPotions.size());
		for (Identifier id : attackPotions) {
			attackIds.add(familyOf(id).toString());
		}
		writeAll(path, ids, clampRefreshSeconds(refreshSeconds), attackIds,
				clampAttackRange(attackRange), clampAttackDelay(attackDelayTicks), targetPlayers, targetMobs,
				clampInstantCount(instantCount));

		cachedResult = null;
		cachedModified = Long.MIN_VALUE;
		cachedSize = Long.MIN_VALUE;
	}

	public static int clampRefreshSeconds(int seconds) {
		return Math.max(0, Math.min(MAX_REFRESH_SECONDS, seconds));
	}

	public static int clampAttackRange(int range) {
		return Math.max(1, Math.min(MAX_ATTACK_RANGE, range));
	}

	public static int clampAttackDelay(int ticks) {
		return Math.max(0, Math.min(MAX_ATTACK_DELAY_TICKS, ticks));
	}

	public static int clampInstantCount(int count) {
		return Math.max(1, Math.min(MAX_INSTANT_COUNT, count));
	}

	private static Attack defaultAttack() {
		return new Attack(defaultAttackEntries(), DEFAULT_ATTACK_RANGE, DEFAULT_ATTACK_DELAY_TICKS, true, true,
				DEFAULT_INSTANT_COUNT);
	}

	private static List<Entry> defaultAttackEntries() {
		List<Entry> entries = new ArrayList<>(DEFAULT_ATTACK_POTIONS.size());
		for (String id : DEFAULT_ATTACK_POTIONS) {
			entries.add(new Entry(Identifier.parse(id)));
		}
		return List.copyOf(entries);
	}

	private static void writeDefault(Path path) throws IOException {
		writeAll(path, DEFAULT_POTIONS, DEFAULT_REFRESH_SECONDS, DEFAULT_ATTACK_POTIONS,
				DEFAULT_ATTACK_RANGE, DEFAULT_ATTACK_DELAY_TICKS, true, true, DEFAULT_INSTANT_COUNT);
	}

	private static void writeAll(
			Path path,
			List<String> ids,
			int refreshSeconds,
			List<String> attackIds,
			int attackRange,
			int attackDelayTicks,
			boolean targetPlayers,
			boolean targetMobs,
			int instantCount
	) throws IOException {
		Path parent = path.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}

		JsonArray potions = new JsonArray();
		for (String id : ids) {
			potions.add(id);
		}
		JsonArray attackPotions = new JsonArray();
		for (String id : attackIds) {
			attackPotions.add(id);
		}

		JsonObject attack = new JsonObject();
		attack.addProperty("range", attackRange);
		attack.addProperty("throw_delay_ticks", attackDelayTicks);
		attack.addProperty("target_players", targetPlayers);
		attack.addProperty("target_mobs", targetMobs);
		attack.addProperty("instant_count", instantCount);
		attack.add("potions", attackPotions);

		JsonObject root = new JsonObject();
		root.addProperty("refresh_seconds", refreshSeconds);
		root.add("potions", potions);
		root.add("attack", attack);

		Files.writeString(path, GSON.toJson(root) + System.lineSeparator(), StandardCharsets.UTF_8);
	}

	private static LoadResult parse(Path path) throws IOException {
		String json = Files.readString(path, StandardCharsets.UTF_8);
		JsonElement parsed = JsonParser.parseString(json);
		if (!parsed.isJsonObject()) {
			return new LoadResult(List.of(), DEFAULT_REFRESH_SECONDS, defaultAttack(),
					"the file must contain a JSON object", List.of());
		}

		JsonObject root = parsed.getAsJsonObject();
		JsonElement potionsElement = root.get("potions");
		if (potionsElement == null || !potionsElement.isJsonArray()) {
			return new LoadResult(List.of(), DEFAULT_REFRESH_SECONDS, defaultAttack(),
					"missing the \"potions\" array", List.of());
		}

		List<String> problems = new ArrayList<>();
		List<Entry> entries = parseEntries(potionsElement.getAsJsonArray(), problems);

		int refreshSeconds = DEFAULT_REFRESH_SECONDS;
		JsonElement refreshElement = root.get("refresh_seconds");
		if (refreshElement != null) {
			if (refreshElement.isJsonPrimitive() && refreshElement.getAsJsonPrimitive().isNumber()) {
				int raw = refreshElement.getAsInt();
				refreshSeconds = clampRefreshSeconds(raw);
				if (raw != refreshSeconds) {
					problems.add("refresh_seconds was limited from " + raw + " to " + refreshSeconds);
				}
			} else {
				problems.add("ignored refresh_seconds: it must be a whole number of seconds");
			}
		}

		Attack attack = parseAttack(root.get("attack"), problems);

		return new LoadResult(List.copyOf(entries), refreshSeconds, attack, null, List.copyOf(problems));
	}

	private static Attack parseAttack(@Nullable JsonElement element, List<String> problems) {
		if (element == null) {
			return defaultAttack();
		}
		if (!element.isJsonObject()) {
			problems.add("ignored attack: it must be a JSON object");
			return defaultAttack();
		}

		JsonObject attack = element.getAsJsonObject();

		List<Entry> entries;
		JsonElement potionsElement = attack.get("potions");
		if (potionsElement == null) {
			entries = defaultAttackEntries();
		} else if (potionsElement.isJsonArray()) {
			entries = parseEntries(potionsElement.getAsJsonArray(), problems);
		} else {
			problems.add("ignored attack.potions: it must be an array");
			entries = defaultAttackEntries();
		}

		int range = DEFAULT_ATTACK_RANGE;
		JsonElement rangeElement = attack.get("range");
		if (rangeElement != null) {
			if (rangeElement.isJsonPrimitive() && rangeElement.getAsJsonPrimitive().isNumber()) {
				int raw = rangeElement.getAsInt();
				range = clampAttackRange(raw);
				if (raw != range) {
					problems.add("attack.range was limited from " + raw + " to " + range);
				}
			} else {
				problems.add("ignored attack.range: it must be a whole number of blocks");
			}
		}

		int delay = DEFAULT_ATTACK_DELAY_TICKS;
		JsonElement delayElement = attack.get("throw_delay_ticks");
		if (delayElement != null) {
			if (delayElement.isJsonPrimitive() && delayElement.getAsJsonPrimitive().isNumber()) {
				int raw = delayElement.getAsInt();
				delay = clampAttackDelay(raw);
				if (raw != delay) {
					problems.add("attack.throw_delay_ticks was limited from " + raw + " to " + delay);
				}
			} else {
				problems.add("ignored attack.throw_delay_ticks: it must be a whole number of ticks");
			}
		}

		boolean targetPlayers = parseBoolean(attack, "target_players", true, problems);
		boolean targetMobs = parseBoolean(attack, "target_mobs", true, problems);

		int instantCount = DEFAULT_INSTANT_COUNT;
		JsonElement instantElement = attack.get("instant_count");
		if (instantElement != null) {
			if (instantElement.isJsonPrimitive() && instantElement.getAsJsonPrimitive().isNumber()) {
				int raw = instantElement.getAsInt();
				instantCount = clampInstantCount(raw);
				if (raw != instantCount) {
					problems.add("attack.instant_count was limited from " + raw + " to " + instantCount);
				}
			} else {
				problems.add("ignored attack.instant_count: it must be a whole number");
			}
		}

		return new Attack(entries, range, delay, targetPlayers, targetMobs, instantCount);
	}

	private static boolean parseBoolean(JsonObject root, String key, boolean fallback, List<String> problems) {
		JsonElement element = root.get(key);
		if (element == null) {
			return fallback;
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()) {
			return element.getAsBoolean();
		}
		problems.add("ignored " + key + ": it must be true or false");
		return fallback;
	}

	private static List<Entry> parseEntries(JsonArray array, List<String> problems) {
		List<Entry> entries = new ArrayList<>();
		Set<Identifier> seen = new HashSet<>();

		for (JsonElement element : array) {
			if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
				problems.add("ignored a list entry that is not a string");
				continue;
			}

			String raw = element.getAsString();
			Identifier id = parseId(raw);
			if (id == null) {
				problems.add("ignored invalid id \"" + raw + "\"");
				continue;
			}

			// Accept long_ and strong_ names from older configs and turn them into
			// the base type, so one entry always covers the whole family.
			Identifier family = familyOf(id);
			Optional<Holder.Reference<Potion>> potion = BuiltInRegistries.POTION.get(family);
			if (potion.isEmpty()) {
				problems.add("ignored \"" + id + "\": use a potion type such as minecraft:swiftness");
				continue;
			}

			if (!seen.add(family)) {
				continue;
			}

			entries.add(new Entry(family));
		}

		return List.copyOf(entries);
	}

	@Nullable
	private static Identifier parseId(String raw) {
		String normalized = raw.trim().toLowerCase(Locale.ROOT);
		if (normalized.isEmpty()) {
			return null;
		}
		if (!normalized.contains(":")) {
			normalized = "minecraft:" + normalized;
		}
		return Identifier.tryParse(normalized);
	}

	/**
	 * True for variant potion ids such as {@code minecraft:long_swiftness} or
	 * {@code minecraft:strong_swiftness}. The picker skips these and lists only
	 * the base types.
	 */
	static boolean isVariant(Identifier id) {
		String path = id.getPath();
		return path.startsWith("long_") || path.startsWith("strong_");
	}

	private static Identifier familyOf(Identifier id) {
		String path = id.getPath();
		String base = path;

		if (path.startsWith("long_") && path.length() > "long_".length()) {
			base = path.substring("long_".length());
		} else if (path.startsWith("strong_") && path.length() > "strong_".length()) {
			base = path.substring("strong_".length());
		}

		return base.equals(path) ? id : Identifier.fromNamespaceAndPath(id.getNamespace(), base);
	}

	private static boolean isInFamily(Potion potion, Identifier familyId) {
		Identifier potionId = BuiltInRegistries.POTION.getKey(potion);
		return potionId != null && familyOf(potionId).equals(familyId);
	}

	private static boolean isPotionItem(Item item) {
		return item == Items.POTION || item == Items.SPLASH_POTION || item == Items.LINGERING_POTION;
	}
}

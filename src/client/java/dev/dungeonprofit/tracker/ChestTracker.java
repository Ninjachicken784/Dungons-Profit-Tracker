package dev.dungeonprofit.tracker;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/** Detects dungeon reward chests, Kismet rerolls and finished runs, and draws the on-screen panel. */
public final class ChestTracker {
	private static final Pattern CHEST_TITLE = Pattern.compile("^(Wood|Gold|Diamond|Emerald|Obsidian|Bedrock)(?: Chest)?$");
	private static final Pattern REWARDS_LINE = Pattern.compile("^(WOOD|GOLD|DIAMOND|EMERALD|OBSIDIAN|BEDROCK) CHEST REWARDS$");
	private static final Pattern CROESUS_TITLE = Pattern.compile("(Master )?(?:Mode )?(?:The )?Catacombs - Floor (VII|VI|V|IV|III|II|I)$");
	private static final Pattern SIDEBAR_FLOOR = Pattern.compile("Catacombs \\(([FM][1-7])\\)");
	private static final Pattern SCORE_LINE = Pattern.compile("^Team Score: \\d+ \\(.+\\)");
	private static final Pattern COINS = Pattern.compile("([\\d,]+) Coins");
	private static final Pattern AMOUNT_SUFFIX = Pattern.compile("^(.*?) x([\\d,]+)$");
	private static final Pattern BOOK = Pattern.compile("([A-Za-z][A-Za-z' -]*?) (X|IX|VIII|VII|VI|V|IV|III|II|I)\\)?$");
	private static final List<String> ROMAN = List.of("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X");
	private static final String ITEMS_URL = "https://api.hypixel.net/v2/resources/skyblock/items";

	private static final Map<String, String> ITEM_IDS = new ConcurrentHashMap<>();
	private static final Map<String, String> ITEM_TIERS = new ConcurrentHashMap<>();
	/** Last fully loaded view of each chest type, keyed by "WOOD", "GOLD", ... */
	private static final Map<String, Snapshot> SNAPSHOTS = new HashMap<>();
	private static String sidebarFloor;
	private static String croesusFloor;
	private static String previousView = "";
	private static Object lastLevel;
	private static long lastRunAt;
	private static int ticks;

	private ChestTracker() { }

	private record Reward(String id, int amount) { }
	private record Snapshot(long cost, boolean usesKey, List<Reward> rewards) { }

	public static void register() {
		loadItemIds();
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) onChat(message); });
		ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay) onChat(message); });
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!(screen instanceof AbstractContainerScreen<?> container)) return;
			String title = clean(screen.getTitle().getString());
			Matcher croesus = CROESUS_TITLE.matcher(title);
			if (croesus.find()) {
				croesusFloor = (croesus.group(1) != null ? "M" : "F") + (ROMAN.indexOf(croesus.group(2)) + 1);
				SNAPSHOTS.clear();
				return;
			}
			if (title.endsWith("Croesus")) {
				SNAPSHOTS.clear();
				return;
			}
			Matcher chest = CHEST_TITLE.matcher(title);
			if (!chest.matches()) return;
			String type = chest.group(1).toUpperCase(Locale.ROOT);
			previousView = "";
			ScreenEvents.afterTick(screen).register(ignored -> readChest(type, container));
		});
		ClientTickEvents.END_CLIENT_TICK.register(ChestTracker::tick);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("dungeonprofittracker", "panel"),
			(graphics, delta) -> drawPanel(graphics));
	}

	private static void tick(Minecraft client) {
		if (client.level != lastLevel) {
			lastLevel = client.level;
			sidebarFloor = null;
			croesusFloor = null;
			SNAPSHOTS.clear();
		}
		if (client.level == null || ++ticks % 20 != 0) return;
		sidebarFloor = null;
		Scoreboard scoreboard = client.level.getScoreboard();
		Objective objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (objective == null) return;
		for (PlayerScoreEntry entry : scoreboard.listPlayerScores(objective)) {
			PlayerTeam team = scoreboard.getPlayersTeam(entry.owner());
			String line = PlayerTeam.formatNameForTeam(team, Component.literal(entry.owner())).getString();
			Matcher matcher = SIDEBAR_FLOOR.matcher(clean(line));
			if (matcher.find()) {
				sidebarFloor = matcher.group(1);
				croesusFloor = null;
				if (!sidebarFloor.equals(TrackerData.selectedFloor())) TrackerData.setSelectedFloor(sidebarFloor);
				return;
			}
		}
	}

	private static String floor() {
		if (sidebarFloor != null) return sidebarFloor;
		return croesusFloor != null ? croesusFloor : TrackerData.selectedFloor();
	}

	private static void readChest(String type, AbstractContainerScreen<?> screen) {
		var slots = screen.getMenu().slots;
		if (slots.size() < 54) return; // chest rows plus player inventory
		long cost = -1;
		boolean usesKey = false;
		for (int index = 0; index < slots.size() - 36; index++) {
			ItemStack stack = slots.get(index).getItem();
			if (!stack.isEmpty() && clean(stack.getHoverName().getString()).equals("Open Reward Chest")) {
				cost = readCost(stack);
				usesKey = needsKey(stack);
			}
		}
		if (cost < 0) return;
		List<Reward> rewards = new ArrayList<>();
		for (int index = 9; index < 18; index++) {
			ItemStack stack = slots.get(index).getItem();
			if (stack.isEmpty()) continue;
			Reward reward = readReward(stack);
			if (reward != null) rewards.add(reward);
		}
		if (rewards.isEmpty()) return;
		// Items arrive slot by slot, so only trust a view that is the same two ticks in a row.
		String view = rewards.toString();
		if (!view.equals(previousView)) {
			previousView = view;
			return;
		}
		Snapshot old = SNAPSHOTS.get(type);
		// The same chest showing other loot can only mean it was rerolled.
		if (old != null && !old.rewards().equals(rewards)) {
			chargeKismet(floor());
		}
		SNAPSHOTS.put(type, new Snapshot(cost, usesKey, rewards));
	}

	private static long readCost(ItemStack button) {
		ItemLore lore = button.get(DataComponents.LORE);
		if (lore == null) return -1;
		for (Component line : lore.lines()) {
			String text = clean(line.getString());
			Matcher matcher = COINS.matcher(text);
			if (matcher.find()) return Long.parseLong(matcher.group(1).replace(",", ""));
			if (text.equals("FREE")) return 0;
		}
		return -1;
	}

	private static boolean needsKey(ItemStack button) {
		ItemLore lore = button.get(DataComponents.LORE);
		return lore != null && lore.lines().stream()
			.anyMatch(line -> clean(line.getString()).contains("Dungeon Chest Key"));
	}

	private static void chargeKismet(String floor) {
		TrackerData.addKismet(floor);
		PriceService.lookup("KISMET_FEATHER").whenComplete((quote, error) -> Minecraft.getInstance().execute(() -> {
			if (quote == null) {
				tell("Kismet counted, but no price was found");
				return;
			}
			TrackerData.addKismetCost(floor, quote.unitPrice());
			tell("Kismet reroll: -" + compact(quote.unitPrice()));
		}));
	}

	private static void chargeKey(String floor) {
		PriceService.lookup("DUNGEON_CHEST_KEY").whenComplete((quote, error) -> Minecraft.getInstance().execute(() -> {
			if (quote == null) {
				tell("No price was found for the Dungeon Chest Key");
				return;
			}
			TrackerData.addKeyCost(floor, quote.unitPrice());
			tell("Dungeon Chest Key: -" + compact(quote.unitPrice()));
		}));
	}

	private static Reward readReward(ItemStack stack) {
		String name = clean(stack.getHoverName().getString());
		if (name.isEmpty()) return null;
		int amount = stack.getCount();
		Matcher suffix = AMOUNT_SUFFIX.matcher(name);
		if (suffix.matches()) {
			name = suffix.group(1);
			amount = Integer.parseInt(suffix.group(2).replace(",", ""));
		}
		if (name.endsWith(" Essence")) {
			return new Reward("ESSENCE_" + tag(name.substring(0, name.length() - 8)), amount);
		}

		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		CompoundTag extra = data == null ? new CompoundTag() : data.copyTag();
		String id = extra.getStringOr("id", "");
		if (id.equals("ENCHANTED_BOOK") || name.startsWith("Enchanted Book")) {
			CompoundTag enchantments = extra.getCompoundOrEmpty("enchantments");
			for (String key : enchantments.keySet()) {
				return new Reward("ENCHANTMENT_" + tag(key) + "_" + enchantments.getIntOr(key, 1), amount);
			}
			String book = bookFromText(name);
			ItemLore lore = stack.get(DataComponents.LORE);
			if (book == null && lore != null) {
				for (Component line : lore.lines()) {
					book = bookFromText(clean(line.getString()));
					if (book != null) break;
				}
			}
			return new Reward(book == null ? "ENCHANTED_BOOK" : book, amount);
		}
		if (!id.isEmpty()) return new Reward(id, amount);
		return new Reward(ITEM_IDS.getOrDefault(name.toLowerCase(Locale.ROOT), tag(name)), amount);
	}

	private static String bookFromText(String text) {
		Matcher matcher = BOOK.matcher(text);
		if (!matcher.find()) return null;
		String enchant = tag(matcher.group(1).replace("Enchanted Book", "").trim());
		if (List.of("BANK", "COMBO", "LAST_STAND", "LEGION", "NO_PAIN_NO_GAIN", "ONE_FOR_ALL",
				"REND", "SOUL_EATER", "SWARM", "WISDOM", "JERRY").contains(enchant)) {
			enchant = "ULTIMATE_" + enchant;
		}
		return "ENCHANTMENT_" + enchant + "_" + (ROMAN.indexOf(matcher.group(2)) + 1);
	}

	private static void onChat(Component message) {
		for (String raw : message.getString().split("\n")) {
			String line = clean(raw);
			Matcher rewards = REWARDS_LINE.matcher(line);
			if (rewards.matches()) {
				claim(rewards.group(1));
			} else if (SCORE_LINE.matcher(line).find() && System.currentTimeMillis() - lastRunAt > 30_000) {
				lastRunAt = System.currentTimeMillis();
				SNAPSHOTS.clear();
				TrackerData.addRun(floor());
			}
		}
	}

	private static void claim(String type) {
		Snapshot chest = SNAPSHOTS.remove(type);
		if (chest == null) {
			tell("Saw a " + type + " chest but could not read its menu, so it was not counted");
			return;
		}
		String floor = floor();
		TrackerData.addChest(floor, chest.cost());
		tell(floor + " " + type + " chest: -" + compact(chest.cost()));
		if (chest.usesKey()) chargeKey(floor);
		for (Reward reward : chest.rewards()) {
			PriceService.lookup(reward.id()).whenComplete((quote, error) -> Minecraft.getInstance().execute(() -> {
				long value = quote == null ? 0 : quote.unitPrice() * reward.amount();
				TrackerData.addLoot(floor, reward.id(), reward.amount(), value);
				tell("+ " + pretty(reward.id()) + " x" + reward.amount() + ": "
					+ (quote == null ? "no price found" : compact(value)));
			}));
		}
	}

	// Layout and colours are taken from the user's picture. Its white background is not drawn.
	private static final int PANEL_WIDTH = 216;
	private static final int ROW = 13;
	private static final int TITLE_COLOR = 0xFF010101;
	private static final int LABEL_COLOR = 0xFF333333;
	private static final int VALUE_COLOR = 0xFF257824;
	private static final int COST_COLOR = 0xFFAE2223;
	private static final int KISMET_COLOR = 0xFFA2225B;
	private static final int PROFIT_COLOR = 0xFF277D24;
	private static final int AVG_COLOR = 0xFF227366;

	private static void drawPanel(GuiGraphicsExtractor graphics) {
		if (!TrackerData.hudVisible()) return;
		var font = Minecraft.getInstance().font;
		TrackerData.FloorStats stats = TrackerData.current();
		var drops = new ArrayList<>(stats.drops.entrySet());
		drops.sort((a, b) -> Long.compare(b.getValue().value, a.getValue().value));
		int shown = Math.min(8, drops.size());
		int left = 6;
		int right = left + PANEL_WIDTH;
		int y = 6;

		String title = "§l" + TrackerData.selectedFloor();
		draw(graphics, title, left + (PANEL_WIDTH - font.width(title)) / 2, y, TITLE_COLOR);
		y += 22;

		if (shown == 0) {
			draw(graphics, "No drops yet", left, y, LABEL_COLOR);
			y += ROW;
		}
		for (int index = 0; index < shown; index++) {
			var drop = drops.get(index);
			String value = compact(drop.getValue().value);
			String amount = " x" + drop.getValue().amount;
			String bold = index == 0 ? "§l" : "";
			String name = font.plainSubstrByWidth(pretty(drop.getKey()),
				PANEL_WIDTH - font.width(value) - font.width(amount) - 24);
			int color = nameColor(drop.getKey());
			draw(graphics, bold + name, left, y, color);
			draw(graphics, amount, left + font.width(bold + name), y, color);
			right(graphics, value, right, y, VALUE_COLOR);
			y += ROW;
		}

		y += 8;
		row(graphics, "Chests", Long.toString(stats.chests), left, right, y, LABEL_COLOR);
		row(graphics, "Chest cost", "§l" + (stats.totalChestCost > 0 ? "-" : "") + compact(stats.totalChestCost), left, right, y + ROW, COST_COLOR);
		row(graphics, "Kismets (" + stats.kismets + ")", (stats.totalKismetCost > 0 ? "-" : "") + compact(stats.totalKismetCost), left, right, y + 2 * ROW, KISMET_COLOR);
		row(graphics, "§lProfit", "§l" + compact(stats.totalProfit), left, right, y + 3 * ROW,
			stats.totalProfit >= 0 ? PROFIT_COLOR : COST_COLOR);
		row(graphics, "Avg per run", compact(stats.averageProfit()), left, right, y + 4 * ROW, AVG_COLOR);
	}

	private static void draw(GuiGraphicsExtractor graphics, String text, int x, int y, int color) {
		graphics.text(Minecraft.getInstance().font, text, x, y, color, false);
	}

	private static void row(GuiGraphicsExtractor graphics, String label, String value, int left, int right, int y, int color) {
		draw(graphics, label, left, y, LABEL_COLOR);
		right(graphics, value, right, y, color);
	}

	private static void right(GuiGraphicsExtractor graphics, String text, int right, int y, int color) {
		draw(graphics, text, right - Minecraft.getInstance().font.width(text), y, color);
	}

	private static int nameColor(String id) {
		if (id.equals("FUMING_POTATO_BOOK")) return 0xFFB0347E;
		if (id.startsWith("ESSENCE_")) return 0xFF6B2F97;
		return switch (ITEM_TIERS.getOrDefault(id, "COMMON")) {
			case "UNCOMMON" -> VALUE_COLOR;
			case "RARE" -> 0xFF2A3F9E;
			case "EPIC" -> 0xFFBA40BB;
			case "LEGENDARY" -> 0xFFC8721C;
			case "MYTHIC" -> 0xFFB0347E;
			default -> LABEL_COLOR;
		};
	}

	private static String compact(long amount) {
		long size = Math.abs(amount);
		if (size >= 1_000_000_000L) return String.format(Locale.US, "%.2fb", amount / 1e9);
		if (size >= 1_000_000L) return String.format(Locale.US, "%.2fm", amount / 1e6);
		if (size >= 1_000L) return String.format(Locale.US, "%.1fk", amount / 1e3);
		return Long.toString(amount);
	}

	private static String pretty(String id) {
		String text = id.startsWith("ENCHANTMENT_") ? id.substring(12) : id.startsWith("ESSENCE_") ? id.substring(8) + "_ESSENCE" : id;
		StringBuilder result = new StringBuilder();
		for (String word : text.split("_")) {
			if (word.isEmpty()) continue;
			if (!result.isEmpty()) result.append(' ');
			result.append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
		}
		return result.toString();
	}

	private static String tag(String name) {
		return name.toUpperCase(Locale.ROOT).replace("'", "").replaceAll("[^A-Z0-9]+", "_").replaceAll("^_|_$", "");
	}

	/** Removes colour codes and the invisible symbols Hypixel puts inside lines. */
	private static String clean(String text) {
		return text.replaceAll("§.", "").replaceAll("[^\\x20-\\x7E]", "").trim();
	}

	private static void tell(String text) {
		var player = Minecraft.getInstance().player;
		if (player != null) player.sendSystemMessage(Component.literal("[DPT] " + text));
	}

	private static void loadItemIds() {
		HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
		HttpRequest request = HttpRequest.newBuilder(URI.create(ITEMS_URL)).timeout(Duration.ofSeconds(20)).GET().build();
		http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenAccept(response -> {
			JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
			for (JsonElement element : body.getAsJsonArray("items")) {
				JsonObject item = element.getAsJsonObject();
				ITEM_IDS.putIfAbsent(clean(item.get("name").getAsString()).toLowerCase(Locale.ROOT), item.get("id").getAsString());
				if (item.has("tier")) ITEM_TIERS.put(item.get("id").getAsString(), item.get("tier").getAsString());
			}
		}).exceptionally(error -> null);
	}
}

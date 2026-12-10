package dev.dungeonprofit.tracker;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;

public final class TrackerData {
	public static final List<String> FLOORS = List.of(
		"F1", "F2", "F3", "F4", "F5", "F6", "F7", "M1", "M2", "M3", "M4", "M5", "M6", "M7"
	);
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = Minecraft.getInstance().gameDirectory.toPath()
		.resolve("config").resolve("dungeon-profit-tracker.json");
	private static Store store = new Store();

	private TrackerData() { }

	public static void load() {
		if (Files.exists(FILE)) {
			try {
				Store loaded = GSON.fromJson(Files.readString(FILE), Store.class);
				if (loaded != null) store = loaded;
			} catch (IOException | JsonParseException exception) {
				System.err.println("[Dungeon Profit Tracker] Could not read saved stats: " + exception.getMessage());
			}
		}
		if (store.floors == null) store.floors = new LinkedHashMap<>();
		for (String floor : FLOORS) {
			if (store.floors.get(floor) == null) store.floors.put(floor, new FloorStats());
			store.floors.get(floor).normalize();
		}
		if (!FLOORS.contains(store.selectedFloor)) store.selectedFloor = "F7";
		save();
	}

	public static void save() {
		try {
			Files.createDirectories(FILE.getParent());
			Files.writeString(FILE, GSON.toJson(store));
		} catch (IOException exception) {
			System.err.println("[Dungeon Profit Tracker] Could not save stats: " + exception.getMessage());
		}
	}

	public static String selectedFloor() { return store.selectedFloor; }
	public static FloorStats current() { return store.floors.get(store.selectedFloor); }

	public static void setSelectedFloor(String floor) {
		if (FLOORS.contains(floor)) {
			store.selectedFloor = floor;
			save();
		}
	}

	public static void addDrop(String itemTag, int amount, long unitPrice) {
		if (amount < 1 || unitPrice < 0) return;
		itemTag = itemTag.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
		Drop drop = current().currentDrops.computeIfAbsent(itemTag, ignored -> new Drop());
		drop.amount += amount;
		drop.unitPrice = unitPrice;
		save();
	}

	public static void setCurrentChestCost(long amount) {
		current().currentChestCost = Math.max(0, amount);
		save();
	}

	public static void completeRun() {
		FloorStats stats = current();
		long dropValue = stats.currentDropValue();
		stats.runs++;
		stats.totalChestCost += stats.currentChestCost;
		stats.totalDropValue += dropValue;
		stats.totalProfit += dropValue - stats.currentChestCost;
		for (Map.Entry<String, Drop> entry : stats.currentDrops.entrySet()) {
			DropTotal total = stats.drops.computeIfAbsent(entry.getKey(), ignored -> new DropTotal());
			total.amount += entry.getValue().amount;
			total.value += entry.getValue().amount * entry.getValue().unitPrice;
		}
		stats.currentChestCost = 0;
		stats.currentDrops.clear();
		save();
	}

	// Automatic tracking. Each call names its floor because prices arrive after a short delay.
	public static void addChest(String floor, long cost) {
		FloorStats stats = store.floors.get(floor);
		stats.chests++;
		stats.totalChestCost += cost;
		stats.totalProfit -= cost;
		save();
	}

	public static void addLoot(String floor, String itemTag, long amount, long value) {
		FloorStats stats = store.floors.get(floor);
		DropTotal total = stats.drops.computeIfAbsent(itemTag, ignored -> new DropTotal());
		total.amount += amount;
		total.value += value;
		stats.totalDropValue += value;
		stats.totalProfit += value;
		save();
	}

	public static void addKismet(String floor) {
		store.floors.get(floor).kismets++;
		save();
	}

	public static void addKismetCost(String floor, long price) {
		FloorStats stats = store.floors.get(floor);
		stats.totalKismetCost += price;
		stats.totalProfit -= price;
		save();
	}

	// A key is part of what the chest cost, so it goes into the chest total.
	public static void addKeyCost(String floor, long price) {
		FloorStats stats = store.floors.get(floor);
		stats.totalChestCost += price;
		stats.totalProfit -= price;
		save();
	}

	public static void addRun(String floor) {
		store.floors.get(floor).runs++;
		save();
	}

	public static boolean hudVisible() { return !store.hudHidden; }

	public static void toggleHud() {
		store.hudHidden = !store.hudHidden;
		save();
	}

	public static void clearCurrentRun() {
		FloorStats stats = current();
		stats.currentChestCost = 0;
		stats.currentDrops.clear();
		save();
	}

	public static final class Store {
		public String selectedFloor = "F7";
		public boolean hudHidden;
		public Map<String, FloorStats> floors = new LinkedHashMap<>();
	}

	public static final class FloorStats {
		public long runs;
		public long chests;
		public long kismets;
		public long totalKismetCost;
		public long totalChestCost;
		public long totalDropValue;
		public long totalProfit;
		public long currentChestCost;
		public Map<String, DropTotal> drops = new LinkedHashMap<>();
		public Map<String, Drop> currentDrops = new LinkedHashMap<>();

		private void normalize() {
			if (drops == null) drops = new LinkedHashMap<>();
			if (currentDrops == null) currentDrops = new LinkedHashMap<>();
		}

		public long currentDropValue() {
			long value = 0;
			for (Drop drop : currentDrops.values()) value += drop.amount * drop.unitPrice;
			return value;
		}

		public long currentProfit() { return currentDropValue() - currentChestCost; }
		public long averageProfit() { return runs == 0 ? 0 : Math.round((double) totalProfit / runs); }
	}

	public static final class Drop {
		public int amount;
		public long unitPrice;
	}

	public static final class DropTotal {
		public long amount;
		public long value;
	}
}


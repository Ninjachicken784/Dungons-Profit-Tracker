package dev.dungeonprofit.tracker;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

public final class PriceService {
	private static final String BAZAAR_URL = "https://api.hypixel.net/v2/skyblock/bazaar";
	private static final String COFL_URL = "https://sky.coflnet.com/api/auctions/tag/";
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
	private static volatile JsonObject bazaarCache;
	private static volatile long bazaarFetchedAt;

	private PriceService() { }
	public static void start() { refreshBazaar().exceptionally(error -> null); }

	public static CompletableFuture<PriceQuote> lookup(String rawTag) {
		String tag = rawTag.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
		if (!tag.matches("[A-Z0-9_]{1,80}")) {
			return CompletableFuture.failedFuture(new IllegalArgumentException("Use an item ID such as WITHER_HELMET."));
		}
		return lowestBin(tag).handle((quote, error) -> error == null ? quote : null)
			.thenCompose(quote -> quote != null ? CompletableFuture.completedFuture(quote) : bazaarPrice(tag));
	}

	private static CompletableFuture<PriceQuote> lowestBin(String tag) {
		String encoded = URLEncoder.encode(tag, StandardCharsets.UTF_8).replace("+", "%20");
		HttpRequest request = HttpRequest.newBuilder(URI.create(COFL_URL + encoded + "/active/bin"))
			.timeout(Duration.ofSeconds(10)).header("User-Agent", "DungeonProfitTracker/0.1").GET().build();
		return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
			if (response.statusCode() != 200) return null;
			JsonArray auctions = JsonParser.parseString(response.body()).getAsJsonArray();
			long lowest = Long.MAX_VALUE;
			for (JsonElement element : auctions) {
				JsonObject auction = element.getAsJsonObject();
				long bid = number(auction, "startingBid");
				long count = Math.max(1, number(auction, "count"));
				if (bid > 0) lowest = Math.min(lowest, bid / count);
			}
			return lowest == Long.MAX_VALUE ? null : new PriceQuote(lowest, "Lowest BIN");
		});
	}

	private static CompletableFuture<PriceQuote> bazaarPrice(String tag) {
		JsonObject cached = bazaarCache;
		if (cached != null && System.currentTimeMillis() - bazaarFetchedAt < 120_000) {
			return CompletableFuture.completedFuture(readBazaar(cached, tag));
		}
		return refreshBazaar().thenApply(json -> readBazaar(json, tag));
	}

	private static CompletableFuture<JsonObject> refreshBazaar() {
		if (bazaarCache != null && System.currentTimeMillis() - bazaarFetchedAt < 120_000) {
			return CompletableFuture.completedFuture(bazaarCache);
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create(BAZAAR_URL)).timeout(Duration.ofSeconds(12)).GET().build();
		return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
			JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
			if (response.statusCode() != 200 || !body.has("products")) {
				throw new IllegalStateException("Hypixel Bazaar price request failed.");
			}
			bazaarCache = body.getAsJsonObject("products");
			bazaarFetchedAt = System.currentTimeMillis();
			return bazaarCache;
		});
	}

	private static PriceQuote readBazaar(JsonObject products, String tag) {
		if (products == null || !products.has(tag)) return null;
		JsonObject status = products.getAsJsonObject(tag).getAsJsonObject("quick_status");
		long price = status == null ? 0 : Math.round(status.get("buyPrice").getAsDouble());
		return price > 0 ? new PriceQuote(price, "Bazaar sell offer") : null;
	}

	private static long number(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value == null || value.isJsonNull() ? 0 : value.getAsLong();
	}

	public record PriceQuote(long unitPrice, String source) { }
}


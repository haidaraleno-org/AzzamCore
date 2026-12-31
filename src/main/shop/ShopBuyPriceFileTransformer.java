package azzam.core.shop;


import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure, comment-preserving transformation of EconomyShopGUI buy/sell YAML price lines. */
public final class ShopBuyPriceFileTransformer {
    private static final Pattern PRICE_LINE = Pattern.compile("^(\\s*)(buy|sell)(\\s*:\\s*)([-+]?(?:\\d+(?:\\.\\d*)?|\\.\\d+))(\\s*(?:#.*)?)$", Pattern.CASE_INSENSITIVE);
    private static final BigDecimal DISABLED_SENTINEL = new BigDecimal("999999999");

    private ShopBuyPriceFileTransformer() {}

    public record PriceSnapshot(BigDecimal basePrice, BigDecimal appliedPrice, BigDecimal previousAppliedPrice) {}
    public record Result(String content, Map<String, PriceSnapshot> snapshots, int buyEntries,
                         int sellEntries, int changedEntries) {}

    /** Compatibility overload used by the original buy-only tests; sell prices remain at 100%. */
    public static Result apply(String relativeFile, String content, BigDecimal buyPercent,
                               Map<String, PriceSnapshot> existingSnapshots) {
        return apply(relativeFile, content, buyPercent, BigDecimal.valueOf(100), existingSnapshots);
    }

    /**
     * applies independent effective percentages to buy and sell base prices.
     * each field has its own ledger key so the original shop configuration is never compounded.
     */
    public static Result apply(String relativeFile, String content, BigDecimal buyPercent, BigDecimal sellPercent,
                               Map<String, PriceSnapshot> existingSnapshots) {
        if (relativeFile == null || content == null || buyPercent == null || sellPercent == null
                || existingSnapshots == null || buyPercent.signum() < 0 || sellPercent.signum() < 0) {
            throw new IllegalArgumentException("Shop pricing inputs must be present and percentages non-negative.");
        }
        String[] lines = content.split("\\R", -1);
        List<String> output = new ArrayList<>(lines.length);
        // the working ledger is copied before editing; I will not mutate the snapshot that describes the previous file state.
        Map<String, PriceSnapshot> nextPriceLedger = new LinkedHashMap<>(existingSnapshots);
        int buySequence = 0;
        int sellSequence = 0;
        int buyEntries = 0;
        int sellEntries = 0;
        // count rows whose rendered prices changed; scanning a file is not the same thing as changing it.
        int priceLinesActuallyChanged = 0;
        for (String line : lines) {
            Matcher matcher = PRICE_LINE.matcher(line);
            if (!matcher.matches()) {
                output.add(line);
                continue;
            }
            String field = matcher.group(2).toLowerCase(java.util.Locale.ROOT);
            int sequence = field.equals("buy") ? ++buySequence : ++sellSequence;
            if (field.equals("buy")) buyEntries++; else sellEntries++;
            BigDecimal percent = field.equals("buy") ? buyPercent : sellPercent;
            // this is the value parsed from this line, not a price from an earlier pass; that distinction stops compounding.
            BigDecimal currentListedPrice;
            try {
                currentListedPrice = new BigDecimal(matcher.group(4));
            } catch (NumberFormatException invalid) {
                output.add(line);
                continue;
            }
            // negative and EconomyShopGUI's disabled/sentinel values are never scaled. I leave those sentinels alone; the shop already has enough strange economics.
            if (currentListedPrice.signum() < 0 || currentListedPrice.compareTo(DISABLED_SENTINEL) == 0) {
                output.add(line);
                continue;
            }
            String key = relativeFile.replace('\\', '/') + "#" + field + "-" + sequence;
            PriceSnapshot previous = existingSnapshots.get(key);
            // keep the pre-rate amount for repeatable transforms; multiplying an already transformed price is how an innocent daily roll turns into economy bullshit.
            BigDecimal priceBeforeTheRateHit = currentListedPrice;
            if (previous != null) {
                // the ledger owns a value only while it matches the last write; owner edits win, even when the YAML looks rough around the edges. I am not overwriting a deliberate admin change to make my file prettier.
                boolean stillMatchesMyLastWrite = currentListedPrice.compareTo(previous.appliedPrice()) == 0
                        || (previous.previousAppliedPrice() != null && currentListedPrice.compareTo(previous.previousAppliedPrice()) == 0);
                // retain each original buy/sell value across rate resets, but adopt direct administrator edits. an automatic roll should not quietly rewrite yesterday into today.
                if (stillMatchesMyLastWrite) priceBeforeTheRateHit = previous.basePrice();
            }
            // the transformed value comes from the preserved base; this is what the shop line should carry after the rate lands.
            BigDecimal adjustedShopPrice = BuyPriceRateMath.totalPrice(priceBeforeTheRateHit, percent);
            // reject values that EconomyShopGUI cannot safely represent before any shop file is touched.
            if (!Double.isFinite(adjustedShopPrice.doubleValue())) {
                throw new IllegalArgumentException("Calculated shop " + field + " price is outside EconomyShopGUI's finite numeric range for " + key + ".");
            }
            // preserve the original YAML line exactly whenever the calculated rate leaves its numeric value unchanged (notably 100%). I leave untouched text alone; a serializer should not invent punctuation just to prove it was awake.
            if (currentListedPrice.compareTo(adjustedShopPrice) == 0) {
                output.add(line);
            } else {
                // render after the numeric result is settled; formatting an intermediate value would make the shop display lie.
                String shopPriceAsYamlText = format(adjustedShopPrice);
                output.add(matcher.group(1) + matcher.group(2) + matcher.group(3) + shopPriceAsYamlText + matcher.group(5));
                priceLinesActuallyChanged++;
            }
            nextPriceLedger.put(key, new PriceSnapshot(priceBeforeTheRateHit, adjustedShopPrice, currentListedPrice));
        }
        return new Result(String.join("\n", output), Map.copyOf(nextPriceLedger), buyEntries, sellEntries, priceLinesActuallyChanged);
    }

    private static String format(BigDecimal value) {
        BigDecimal normalized = value.setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        return normalized.signum() == 0 ? "0" : normalized.toPlainString();
    }
}

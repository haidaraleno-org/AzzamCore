package id.azzam.server.core.shop;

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
     * Applies independent effective percentages to buy and sell base prices.
     * Each field has its own ledger key so the original shop configuration is never compounded.
     */
    public static Result apply(String relativeFile, String content, BigDecimal buyPercent, BigDecimal sellPercent,
                               Map<String, PriceSnapshot> existingSnapshots) {
        if (relativeFile == null || content == null || buyPercent == null || sellPercent == null
                || existingSnapshots == null || buyPercent.signum() < 0 || sellPercent.signum() < 0) {
            throw new IllegalArgumentException("Shop pricing inputs must be present and percentages non-negative.");
        }
        String[] lines = content.split("\\R", -1);
        List<String> output = new ArrayList<>(lines.length);
        Map<String, PriceSnapshot> nextSnapshots = new LinkedHashMap<>(existingSnapshots);
        int buySequence = 0;
        int sellSequence = 0;
        int buyEntries = 0;
        int sellEntries = 0;
        int changedEntries = 0;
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
            BigDecimal current;
            try {
                current = new BigDecimal(matcher.group(4));
            } catch (NumberFormatException invalid) {
                output.add(line);
                continue;
            }
            // Changed: negative and EconomyShopGUI's disabled/sentinel values are never scaled.
            if (current.signum() < 0 || current.compareTo(DISABLED_SENTINEL) == 0) {
                output.add(line);
                continue;
            }
            String key = relativeFile.replace('\\', '/') + "#" + field + "-" + sequence;
            PriceSnapshot previous = existingSnapshots.get(key);
            BigDecimal base = current;
            if (previous != null) {
                boolean isManagedValue = current.compareTo(previous.appliedPrice()) == 0
                        || (previous.previousAppliedPrice() != null && current.compareTo(previous.previousAppliedPrice()) == 0);
                // Changed: retain each original buy/sell value across rate resets, but adopt direct administrator edits.
                if (isManagedValue) base = previous.basePrice();
            }
            BigDecimal applied = BuyPriceRateMath.totalPrice(base, percent);
            // Changed: reject values that EconomyShopGUI cannot safely represent before any shop file is touched.
            if (!Double.isFinite(applied.doubleValue())) {
                throw new IllegalArgumentException("Calculated shop " + field + " price is outside EconomyShopGUI's finite numeric range for " + key + ".");
            }
            // Changed: preserve the original YAML line exactly whenever the calculated rate leaves its numeric value unchanged (notably 100%).
            if (current.compareTo(applied) == 0) {
                output.add(line);
            } else {
                String rendered = format(applied);
                output.add(matcher.group(1) + matcher.group(2) + matcher.group(3) + rendered + matcher.group(5));
                changedEntries++;
            }
            nextSnapshots.put(key, new PriceSnapshot(base, applied, current));
        }
        return new Result(String.join("\n", output), Map.copyOf(nextSnapshots), buyEntries, sellEntries, changedEntries);
    }

    private static String format(BigDecimal value) {
        BigDecimal normalized = value.setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        return normalized.signum() == 0 ? "0" : normalized.toPlainString();
    }
}

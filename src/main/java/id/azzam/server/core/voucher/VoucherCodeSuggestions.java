package id.azzam.server.core.voucher;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/** Pure helper for safe, bounded voucher-code tab-completion suggestions. */
public final class VoucherCodeSuggestions {
    private VoucherCodeSuggestions() {}

    public static List<String> filter(Collection<String> candidates, Predicate<String> include, int limit) {
        if (candidates == null || include == null || limit < 1) return List.of();
        // Changed: obtain a Stream from the Collection before applying filter/sort/limit operations.
        return candidates.stream()
                .filter(Objects::nonNull)
                .filter(include)
                .sorted()
                .limit(limit)
                .toList();
    }
}

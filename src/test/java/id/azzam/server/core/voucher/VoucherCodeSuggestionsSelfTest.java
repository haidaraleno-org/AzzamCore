package id.azzam.server.core.voucher;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Regression test for filtering voucher codes returned as a Bukkit ConfigurationSection key Set. */
public final class VoucherCodeSuggestionsSelfTest {
    private VoucherCodeSuggestionsSelfTest() {}

    public static void main(String[] args) {
        Set<String> codes = new LinkedHashSet<>(List.of("Z-CLAIMING", "B-CLAIMING", "A-AVAILABLE", "C-CLAIMING"));
        // Changed: exercise a Set input, catching the former missing .stream() compilation error.
        List<String> actual = VoucherCodeSuggestions.filter(codes, code -> code.endsWith("CLAIMING"), 2);
        if (!actual.equals(List.of("B-CLAIMING", "C-CLAIMING"))) {
            throw new IllegalStateException("Voucher code suggestion filtering failed: " + actual);
        }
        if (!VoucherCodeSuggestions.filter(codes, ignored -> true, 0).isEmpty()) {
            throw new IllegalStateException("A non-positive suggestion limit must return no results.");
        }
        System.out.println("Voucher code suggestion self-test passed (Set input/filter/sort/limit).");
    }
}

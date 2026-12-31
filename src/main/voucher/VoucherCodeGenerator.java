package azzam.core.voucher;


import java.security.SecureRandom;

/** Generates unbranded voucher codes from a cryptographically secure random source. */
public final class VoucherCodeGenerator {
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    private VoucherCodeGenerator() {}

    public static String generate(SecureRandom random, int configuredGroups, int configuredCharactersPerGroup) {
        if (random == null) throw new IllegalArgumentException("A SecureRandom source is required.");
        int groups = Math.max(3, Math.min(6, configuredGroups));
        int chars = Math.max(4, Math.min(6, configuredCharactersPerGroup));
        StringBuilder code = new StringBuilder();
        for (int group = 0; group < groups; group++) {
            // hyphens are visual separators only; every displayed code character is randomly selected. if the provider is unavailable, preserve the claim for reconciliation instead of bluffing.
            if (group > 0) code.append('-');
            for (int i = 0; i < chars; i++) code.append(ALPHABET[random.nextInt(ALPHABET.length)]);
        }
        return code.toString();
    }
}

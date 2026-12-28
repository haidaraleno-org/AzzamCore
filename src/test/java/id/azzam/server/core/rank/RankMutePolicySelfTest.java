package id.azzam.server.core.rank;

import java.time.Instant;

/** Dependency-free checks for AzzamCore's temporary rank-overlay moderation policy. */
public final class RankMutePolicySelfTest {
    private RankMutePolicySelfTest() {}

    public static void main(String[] args) {
        // Changed: a staff member can moderate lower ranks but cannot moderate equal/higher ranks.
        require(RankMutePolicy.mayModerate(false, 8, 7), "Helper must be able to moderate a lower-ranked creator/player.");
        require(!RankMutePolicy.mayModerate(false, 8, 8), "Helper must not moderate another Helper.");
        require(!RankMutePolicy.mayModerate(false, 8, 10), "Helper must not moderate a Moderator.");
        require(RankMutePolicy.mayModerate(true, 0, 13), "Console must be able to moderate Owner if necessary.");

        // Changed: every MUTED overlay must have a finite expiry so the original rank is always restored automatically.
        require(RankMutePolicy.acceptsExpiry(false, Instant.parse("2026-12-26T00:00:00Z")), "Finite temporary mutes must be accepted.");
        require(!RankMutePolicy.acceptsExpiry(true, null), "Permanent mutes must not be accepted by the temporary overlay system.");
        require(!RankMutePolicy.acceptsExpiry(false, null), "A missing expiry must be rejected.");

        // Changed: maximum-duration comparison is inclusive and based on absolute UTC instants.
        Instant maximum = Instant.parse("2026-12-31T00:00:00Z");
        require(RankMutePolicy.withinMaximum(Instant.parse("2026-12-31T00:00:00Z"), maximum), "The maximum boundary must be allowed.");
        require(!RankMutePolicy.withinMaximum(Instant.parse("2027-01-01T00:00:00Z"), maximum), "A longer mute must be rejected.");
        require(!RankMutePolicy.withinMaximum(null, maximum), "A missing expiry must not pass the duration guard.");
        System.out.println("Rank moderation policy checks passed (strict rank hierarchy, finite mute expiry required, max duration).");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}

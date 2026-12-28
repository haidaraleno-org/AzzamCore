package id.azzam.server.core.rank;

import java.time.Instant;

/** Pure moderation policy shared by the runtime service and its self-tests. */
public final class RankMutePolicy {
    private RankMutePolicy() {}

    /** Changed: staff may moderate only players whose highest recognized rank is strictly lower. */
    public static boolean mayModerate(boolean console, int actorWeight, int targetWeight) {
        return console || actorWeight > targetWeight;
    }

    /** Changed: every MUTED parent must expire so the player's original rank is automatically restored. */
    public static boolean acceptsExpiry(boolean permanent, Instant expiresAt) {
        return !permanent && expiresAt != null;
    }

    /** Changed: in-game mute durations must end no later than the configured maximum UTC instant. */
    public static boolean withinMaximum(Instant requestedExpiry, Instant maximumExpiry) {
        return requestedExpiry != null && maximumExpiry != null && !requestedExpiry.isAfter(maximumExpiry);
    }
}

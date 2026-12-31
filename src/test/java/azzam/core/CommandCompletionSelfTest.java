package azzam.core;

// point source/config fixture reads at the restructured src/main and src/test folders. the assertion is intentionally fussy; this bug has already had its turn.


import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Build-time contract test for every registered AzzamCore command and its argument-completion branches. */
public final class CommandCompletionSelfTest {
    // include the newly registered /vault command in dispatcher and completion coverage.
    private static final Pattern REGISTERED = Pattern.compile("register\\(\\\"([^\\\"]+)\\\"");

    private CommandCompletionSelfTest() {}

    public static void main(String[] args) throws Exception {
        Path source = args.length == 0 ? Path.of("src/main/core/AzzamCorePlugin.java") : Path.of(args[0]);
        String pluginSource = Files.readString(source);
        // verify the Danger Zone preview, clickable confirmation, and scoped combat bypass together. A broken click should be caught here, not discovered by staff in front of players.
        String combatServiceSource = Files.readString(Path.of("src/main/combat/CombatService.java"));
        if (!pluginSource.contains("ClickEvent.runCommand(\"/azzamcore dangerzone teleport confirm\")")
                || !pluginSource.contains("combat.teleportToDangerZoneCenter(player)")
                || !combatServiceSource.contains("public synchronized boolean teleportToDangerZoneCenter(Player player)")
                || !combatServiceSource.contains("dangerZoneAdminTeleport.get()")) {
            throw new IllegalStateException("Danger Zone staff teleport must expose a clickable confirmation and bypass only its own combat-tag lock.");
        }
        // staff /tp bypass requires an actual argument; player-owned and player-triggered explosions must create tags.
        if (!combatServiceSource.contains("root.equals(\"tp\") && parts.length > 1 && player.hasPermission(\"essentials.tp\")")
                || !combatServiceSource.contains("TeleportCause.COMMAND")
                || !combatServiceSource.contains("onAttributedBlockExplosionDamage")
                || !combatServiceSource.contains("onAttributedEntityExplosion")
                || !combatServiceSource.contains("onExplosiveBlockInteract")
                || !combatServiceSource.contains("onExplosiveBlockIgnite")
                || !combatServiceSource.contains("getIgnitingEntity()")
                || !combatServiceSource.contains("onPlayerAttributedTntPrime")
                || !combatServiceSource.contains("TNTPrimeEvent")
                || !combatServiceSource.contains("getPrimingEntity()")
                || !combatServiceSource.contains("getPrimingBlock()")
                || !combatServiceSource.contains("recentBlockInteractions")
                || !combatServiceSource.contains("liveRecentBlockInteraction")
                || !combatServiceSource.contains("ownerForExplosiveEntity")
                || !combatServiceSource.contains("onPlayerPlacedExplosiveEntity")
                || !combatServiceSource.contains("onPlayerIgnitesCreeper")
                || !combatServiceSource.contains("EntityCombustByEntityEvent")
                || !combatServiceSource.contains("entity instanceof Creeper || entity instanceof EnderCrystal || entity instanceof ExplosiveMinecart")
                || !combatServiceSource.contains("EntityPlaceEvent")
                || !combatServiceSource.contains("ExplosiveMinecart")
                || !combatServiceSource.contains("EnderCrystal")
                || !combatServiceSource.contains("onPrimedTntSpawn")
                || !combatServiceSource.contains("getExplodedBlockState()")
                || !combatServiceSource.contains("long expiresAt = System.currentTimeMillis() + 1_500L")
                || !combatServiceSource.contains("double radius = 8.0")
                || !combatServiceSource.contains("Tameable tameable")
                || !combatServiceSource.contains("AreaEffectCloud cloud && cloud.getSource() instanceof Player player")) {
            throw new IllegalStateException("Combat must allow MOD+ /tp only and attribute player-caused explosive/tameable damage.");
        }
        Matcher matcher = REGISTERED.matcher(pluginSource);
        List<String> registered = new ArrayList<>();
        while (matcher.find()) registered.add(matcher.group(1));
        if (registered.isEmpty()) throw new IllegalStateException("No AzzamCore BasicCommand registrations were discovered.");
        if (registered.size() != registered.stream().distinct().count()) throw new IllegalStateException("Duplicate AzzamCore command registration found.");

        // mischief Protocol is a protected /azzamcore subcommand, never a separately registered command label. future-me gets no benefit of the doubt here.
        if (registered.contains("troll") || !pluginSource.contains("case \"troll\" -> { if (mischiefProtocol != null)")) {
            throw new IllegalStateException("The prank module must be routed only through /azzamcore troll.");
        }
        Set<String> dispatchAliases = Set.of("gems", "exchangegems", "rankshop", "vault", "redeem", "daily", "weekly", "bank", "paycash", "quests", "spawn", "rtp", "fly", "passive", "playtime", "seen", "warn", "warnings",
                "clearwarnings", "unwarn", "freeze", "unfreeze", "clearchat", "azzamcore", "mute", "unmute", "kick",
                "tempban", "temp-ban", "ban", "ban-ip", "unban", "unban-ip", "dropcash", "achievements");
        String dispatchStart = pluginSource.substring(pluginSource.indexOf("public void execute(CommandSourceStack source"));
        for (String label : registered) {
            if (!dispatchAliases.contains(label)) throw new IllegalStateException("Registered command has no tested dispatcher route: /" + label);
            boolean routed = dispatchStart.contains("case \"" + label + "\"")
                    || (label.equals("temp-ban") && dispatchStart.contains("case \"tempban\", \"temp-ban\""));
            if (!routed) throw new IllegalStateException("Registered command is missing from the BasicCommand dispatch switch: /" + label);
        }

        TestContext console = new TestContext(true, true);
        TestContext player = new TestContext(false, true);
        TestContext noPermissions = new TestContext(false, false);
        // verify zero-character completion still returns every permitted root/subcommand and first-argument suggestion. it looked harmless once; the fixture says otherwise.
        if (!CommandCompletionEngine.complete("azzamcore", new String[0], console).containsAll(List.of("rank", "rate", "bank", "troll"))
                || !CommandCompletionEngine.complete("bank", new String[0], player).containsAll(List.of("balance", "deposit", "withdraw", "transfer"))
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"bank", ""}, console).containsAll(List.of("info", "set", "add", "remove", "create", "delete", "reset"))
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"bank", "info", ""}, console).containsAll(List.of("Alice", "Bob"))
                || CommandCompletionEngine.complete("azzamcore", new String[]{"bank", "info", ""}, console).stream().anyMatch(value -> value.equals("*") || value.equals("**"))
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"bank", "set", ""}, console).containsAll(List.of("Alice", "Bob", "*", "**"))
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"bank", "set", "Alice", ""}, console).containsAll(List.of("100", "1000", "1000000"))) {
            throw new IllegalStateException("Empty-argument completion must list all available root, bank-subcommand, and bank-target choices.");
        }
        // model VIP+ accurately: they may use the spawn-only /fly toggle but not its MOD+-only speed controls.
        TestContext vipOnly = new TestContext(false, false, Set.of("azzamcore.fly"));
        List<Scenario> scenarios = List.of(
                // exercise every implemented argument depth for each public command. shallow autocomplete tests miss the branches where command trees trip over their own shoelaces.
                s("gems", new String[]{"b"}, "balance"), s("gems", new String[]{"e"}, "exchange"), s("gems", new String[]{"r"}, "ranks", "rankshop"), s("gems", new String[]{"s"}, "shop"),
                s("exchangegems", new String[]{"5"}, "5", "50", "500", "5000"),
                s("exchangegems", new String[]{"1"}, "1", "1000", "100000", "1000000"),
                s("rankshop", new String[]{}), s("vault", new String[]{}),
                s("redeem", new String[]{"A"}),
                s("daily", new String[]{"c"}, "claim"), s("daily", new String[]{"i"}, "info"),
                s("weekly", new String[]{"c"}, "claim"), s("weekly", new String[]{"i"}, "info"),
                s("playtime", new String[]{}), s("passive", new String[]{}),
                // cover the bank shortcuts and prove cash transfer completion sees any online recipient.
                s("bank", new String[]{}), s("bank", new String[]{"b"}, "balance"),
                s("bank", new String[]{"d"}, "deposit"), s("bank", new String[]{"deposit", "1"}, "1000"),
                s("bank", new String[]{"withdraw", "1"}, "1000"),
                s("bank", new String[]{"transfer", "A"}, "Alice"),
                s("bank", new String[]{"transfer", "Alice", "1"}, "1000"),
                // check the direct cash-voucher command has useful amount completion. the failure branch is the part that deserves the suspicious stare.
                s("dropcash", new String[]{"1"}, "100", "1000", "10000"),
                // verify all Mischief Protocol actions, separate fictional-name completion, and real-player-only targets. that regression already wasted enough of my afternoon; this check stays.
                s("azzamcore", new String[]{"t"}, "troll"),
                s("azzamcore", new String[]{"troll", "f"}, "fakeop", "fakejoin", "fakeleave", "fakedeath", "fakecrash", "fakeadvancement", "fakechallenge", "fakechat", "fakewhisper", "fakeactionbar"),
                s("azzamcore", new String[]{"troll", "s"}, "scare"),
                s("azzamcore", new String[]{"troll", "l"}, "lightning"),
                s("azzamcore", new String[]{"troll", "fakeop", "A"}, "Alice"),
                s("azzamcore", new String[]{"troll", "fakejoin", ""}, "Notch", "Herobrine", "Steve"),
                s("azzamcore", new String[]{"troll", "fakechat", ""}, "Notch", "Herobrine", "Steve"),
                s("azzamcore", new String[]{"troll", "fakeactionbar", "A"}, "Alice"),
                s("azzamcore", new String[]{"troll", "fakedeath", "Notch", ""}, "Herobrine"),
                s("azzamcore", new String[]{"troll", "fakeadvancement", "Notch", "S"}, "Stone Age"),
                s("azzamcore", new String[]{"troll", "fakechallenge", "Notch", "C"}, "Cover Me in Debris"),
                s("azzamcore", new String[]{"troll", "fakewhisper", "A"}, "Alice"),
                s("azzamcore", new String[]{"troll", "fakewhisper", "Alice", "N"}, "Notch"),
                s("paycash", new String[]{"A"}, "Alice"), s("paycash", new String[]{"Alice", "1"}, "1000"),
                s("quests", new String[]{}), s("achievements", new String[]{}), s("spawn", new String[]{}), s("rtp", new String[]{}), s("fly", new String[]{}),
                // the MOD+ receive the custom fly-speed branch and its supported values; ordinary ranks do not.
                s("fly", new String[]{"s"}, "speed"), s("fly", new String[]{"speed", "1"}, "1", "10"),
                s("fly", new String[]{"speed", "5"}, "5"), s("fly", new String[]{"speed", "r"}, "reset"),
                s("seen", new String[]{"A"}, "Alice"),
                s("warn", new String[]{"A"}, "Alice"), s("warn", new String[]{"Alice", "S"}, "Spam"),
                s("warnings", new String[]{"A"}, "Alice"), s("clearwarnings", new String[]{"A"}, "Alice"),
                s("unwarn", new String[]{"A"}, "Alice"), s("freeze", new String[]{"A"}, "Alice"),
                s("unfreeze", new String[]{"B"}, "Bob"), s("clearchat", new String[]{}),
                s("mute", new String[]{"A"}, "Alice"), s("mute", new String[]{"Alice", "1"}, "1h"),
                s("mute", new String[]{"Alice", "1h", "S"}, "Spam"),
                s("unmute", new String[]{"A"}, "Alice"), s("unmute", new String[]{"Alice", "S"}, "Spam"),
                s("kick", new String[]{"A"}, "Alice"), s("kick", new String[]{"Alice", "S"}, "Spam"),
                s("tempban", new String[]{"A"}, "Alice"), s("tempban", new String[]{"Alice", "1"}, "1d"),
                s("tempban", new String[]{"Alice", "1d", "S"}, "Spam"),
                s("temp-ban", new String[]{"A"}, "Alice"), s("ban", new String[]{"A"}, "Alice"),
                s("ban", new String[]{"Alice", "S"}, "Spam"), s("ban-ip", new String[]{"A"}, "Alice"),
                s("ban-ip", new String[]{"Alice", "1"}, "1d", "1h", "1m", "1w", "1y"),
                s("ban-ip", new String[]{"Alice", "1d", "S"}, "Spam"),
                s("unban", new String[]{"A"}, "Alice"), s("unban-ip", new String[]{"1"}, "127.0.0.1"),
                s("azzamcore", new String[]{"s"}, "shop-rate"),
                // exercise the new DEV+ bank admin action, player selector, wildcard, and amount positions. i have seen this failure disguise itself as a harmless refactor; not buying it.
                s("azzamcore", new String[]{"b"}, "bank"),
                s("azzamcore", new String[]{"bank", "s"}, "set"),
                s("azzamcore", new String[]{"bank", "set", "A"}, "Alice"),
                s("azzamcore", new String[]{"bank", "set", "*"}, "*", "**"),
                s("azzamcore", new String[]{"bank", "add", "Alice", "1"}, "1000", "10000"),
                s("azzamcore", new String[]{"e"}, "eco-give"), s("azzamcore", new String[]{"k"}, "kitpayout"),
                s("azzamcore", new String[]{"kitpayout", "A"}, "Alice"),
                s("azzamcore", new String[]{"kitpayout", "Alice", "m"}, "mvp", "mythic"),
                s("azzamcore", new String[]{"eco-give", "A"}, "Alice"),
                s("azzamcore", new String[]{"eco-give", "Alice", "1"}, "1000", "10000"),
                s("azzamcore", new String[]{"q"}, "quest"),
                // verify all-world NPC removal and configurable Danger Zone staff controls.
                s("azzamcore", new String[]{"n"}, "npc"),
                s("azzamcore", new String[]{"npc", "r"}, "remove"),
                s("azzamcore", new String[]{"npc", "remove", "a"}, "all"),
                // verify the new Banker public reference is suggested for the NPC spawn command. the fixture is deliberately small so the assertion, not the test scaffolding, does the talking.
                s("azzamcore", new String[]{"npc", "remove", "b"}, "banker"),
                s("azzamcore", new String[]{"dangerzone", "s"}, "status", "start", "stop"),
                // verify both the new coordinate-preview action and its click-confirm argument are suggested. this boundary has a habit of finding the one path nobody thought to exercise.
                s("azzamcore", new String[]{"dangerzone", "t"}, "teleport"),
                s("azzamcore", new String[]{"dangerzone", "teleport", "c"}, "confirm"),
                s("azzamcore", new String[]{"rate", "s"}, "show", "set"),
                s("azzamcore", new String[]{"rate", "r"}, "reset"),
                s("azzamcore", new String[]{"rate", "set", "5"}, "500000"),
                s("azzamcore", new String[]{"shop-rate", "s"}, "show", "set"),
                s("azzamcore", new String[]{"shop-rate", "r"}, "reset"),
                s("azzamcore", new String[]{"shop-rate", "set", "1"}, "100", "101", "105", "110"),
                s("azzamcore", new String[]{"shop-rate", "set", "0"}, "0", "0.01"),
                s("azzamcore", new String[]{"debug", "s"}, "status"),
                // quest-NPC setup completion is a staff-only, explicit argument sequence.
                s("azzamcore", new String[]{"quest", "n"}, "npc"),
                s("azzamcore", new String[]{"quest", "npc", "s"}, "set"),
                s("azzamcore", new String[]{"quest", "npc", "set", "t"}, "town-steward"),
                s("azzamcore", new String[]{"rank", "b"}, "benefits"),
                s("azzamcore", new String[]{"rank", "benefits", "d"}, "dev"),
                s("azzamcore", new String[]{"voucher", "g"}, "give"),
                s("azzamcore", new String[]{"voucher", "give", "A"}, "Alice"),
                s("azzamcore", new String[]{"voucher", "give", "Alice", "c"}, "cash-voucher"),
                s("azzamcore", new String[]{"voucher", "give", "Alice", "cash-voucher", "1"}, "1000"),
                s("azzamcore", new String[]{"voucher", "give", "Alice", "rank-voucher", "v"}, "vip"),
                s("azzamcore", new String[]{"voucher", "i"}, "issue"),
                s("azzamcore", new String[]{"voucher", "issue", "r"}, "rank", "rupiah"),
                s("azzamcore", new String[]{"voucher", "issue", "rank", "v"}, "vip", "vipplus"),
                s("azzamcore", new String[]{"voucher", "issue", "gems", "1"}, "1", "10", "100", "1000"),
                s("azzamcore", new String[]{"voucher", "issue", "crate-key", "b"}, "basic"),
                s("azzamcore", new String[]{"voucher", "issue", "reward", "s"}, "starter-supplies"),
                s("azzamcore", new String[]{"voucher", "issue", "rupiah", "1"}, "10000", "100000", "1000000"),
                s("azzamcore", new String[]{"voucher", "issue", "gems", "10", "1"}, "1d"),
                s("azzamcore", new String[]{"voucher", "issue", "rank", "vip", "1", "f"}, "force"),
                s("azzamcore", new String[]{"voucher", "issue", "rank", "vip", "1", "d"}, "downgrade"),
                s("azzamcore", new String[]{"voucher", "info", "A"}, "ABCD-EFGH"),
                s("azzamcore", new String[]{"voucher", "revoke", "A"}, "ABCD-EFGH"),
                s("azzamcore", new String[]{"voucher", "resolve", "A"}, "ABCD-EFGH"),
                s("azzamcore", new String[]{"voucher", "resolve", "ABCD-EFGH", "r"}, "redeemed"),
                s("azzamcore", new String[]{"transaction", "s"}, "status"),
                s("azzamcore", new String[]{"transaction", "status", "E"}, "EX-123"),
                s("azzamcore", new String[]{"transaction", "resolve", "E"}, "EX-123"),
                s("azzamcore", new String[]{"transaction", "resolve", "EX-123", "r"}, "refund")
        );

        Set<String> scenarioLabels = scenarios.stream().map(Scenario::command).collect(Collectors.toSet());
        for (String label : registered) {
            if (!scenarioLabels.contains(label)) throw new IllegalStateException("No completion scenario covers registered command /" + label);
        }
        int checked = 0;
        for (Scenario scenario : scenarios) {
            List<String> actual = CommandCompletionEngine.complete(scenario.command(), scenario.args(), console);
            if (!actual.containsAll(scenario.expected())) {
                throw new IllegalStateException("Completion mismatch for /" + scenario.command() + " "
                        + String.join(" ", scenario.args()) + ": expected " + scenario.expected() + " but got " + actual);
            }
            checked++;
        }

        // run user-context checks separately because console-only completion must never leak to in-game senders. loosening this assertion would merely make the bug quieter, not less real.
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"rate", "s"}, player).equals(List.of("show"))
                || CommandCompletionEngine.complete("azzamcore", new String[]{"rate", "r"}, player).contains("reset")
                || CommandCompletionEngine.complete("azzamcore", new String[]{"shop-rate", "r"}, player).contains("reset")) {
            throw new IllegalStateException("Players must not receive console-only UTC rate reset suggestions.");
        }
        if (CommandCompletionEngine.complete("passive", new String[]{}, noPermissions).size() != 0) {
            throw new IllegalStateException("The public /passive toggle must not suggest unsupported arguments.");
        }
        // the MOD+ get only the Mischief Protocol root path and its action/target suggestions, not administrative root help.
        TestContext modOnly = new TestContext(false, false, Set.of("azzamcore.troll"));
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"t"}, modOnly).equals(List.of("troll"))
                || !CommandCompletionEngine.complete("azzamcore", new String[0], modOnly).equals(List.of("troll"))
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"troll", "f"}, modOnly).containsAll(List.of("fakeop", "fakedeath", "fakecrash", "fakeadvancement", "fakechallenge", "fakechat", "fakewhisper", "fakeactionbar"))
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"troll", "fakeop", "A"}, modOnly).contains("Alice")
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"troll", "fakejoin", ""}, modOnly).contains("Notch")
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"troll", "fakechat", ""}, modOnly).contains("Herobrine")
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"troll", "fakeactionbar", ""}, modOnly).contains("Alice")
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"t"}, noPermissions).isEmpty()
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"troll", "f"}, noPermissions).isEmpty()) {
            throw new IllegalStateException("Only MOD+ may discover /azzamcore troll and its Mischief Protocol actions.");
        }
        // lower-ranked players cannot discover the MOD+-only flight-speed command or its numeric settings. this was one of those impossible states with excellent attendance.
        if (!CommandCompletionEngine.complete("fly", new String[]{"s"}, player).contains("speed")
                || !CommandCompletionEngine.complete("fly", new String[]{"speed", "1"}, player).contains("10")
                || !CommandCompletionEngine.complete("fly", new String[]{"speed", "r"}, player).contains("reset")
                || !CommandCompletionEngine.complete("fly", new String[]{"s"}, vipOnly).isEmpty()
                || !CommandCompletionEngine.complete("fly", new String[]{"s"}, noPermissions).isEmpty()) {
            throw new IllegalStateException("Only MOD+ should receive /fly speed completion; VIP+ must retain only the spawn-flight toggle.");
        }
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"npc", "r"}, noPermissions).isEmpty()
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"dangerzone", "s"}, noPermissions).isEmpty()
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"dangerzone", "t"}, noPermissions).isEmpty()
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"dangerzone", "teleport", "c"}, noPermissions).isEmpty()) {
            throw new IllegalStateException("NPC and Danger Zone management suggestions must remain staff-only.");
        }
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"dangerzone", "teleport", "c"}, player).contains("confirm")) {
            throw new IllegalStateException("The Danger Zone confirmation suggestion must remain available to authorized in-game staff.");
        }
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"bank", "s"}, noPermissions).isEmpty()) {
            throw new IllegalStateException("Bank administration completion must not leak without azzamcore.bank.manage.");
        }
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"npc", "s"}, player).contains("spawn")
                || CommandCompletionEngine.complete("azzamcore", new String[]{"npc", "s"}, console).contains("spawn")
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"npc", "spawn", "b"}, player).contains("banker")) {
            throw new IllegalStateException("NPC spawn completion must require an in-game DEV location and expose the new Banker reference.");
        }
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"voucher", "issue", "rank", "d"}, console).isEmpty()) {
            throw new IllegalStateException("Rank-voucher completion must not expose DEV or other non-premium groups.");
        }
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"voucher", "issue", "rank", "v"}, console).contains("vip")) {
            throw new IllegalStateException("Premium rank-voucher suggestions are missing.");
        }
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"shop-rate", "s"}, noPermissions).equals(List.of("show"))) {
            throw new IllegalStateException("Senders without shop-rate permission must not receive manual-set completion.");
        }
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"quest", "npc", "set", "t"}, noPermissions).isEmpty()) {
            throw new IllegalStateException("Quest-NPC administration completion must not leak to unauthorized players.");
        }
        if (!CommandCompletionEngine.complete("azzamcore", new String[]{"shop-rate", "set", "1"}, console).contains("1000000")
                || !CommandCompletionEngine.complete("azzamcore", new String[]{"shop-rate", "set", "1"}, player).contains("110")) {
            throw new IllegalStateException("Console unrestricted and player-bounded shop-rate completions are not separated.");
        }
        for (String restricted : List.of("mute", "unmute", "kick", "tempban", "ban", "ban-ip", "warn", "warnings",
                "clearwarnings", "unwarn", "freeze", "unfreeze", "clearchat")) {
            if (!CommandCompletionEngine.complete(restricted, new String[]{"A"}, noPermissions).isEmpty()) {
                throw new IllegalStateException("Restricted completion leaked for /" + restricted + " without permission.");
            }
        }
        if (!CommandCompletionEngine.complete("redeem", new String[]{"A"}, console).isEmpty()) {
            throw new IllegalStateException("Voucher bearer codes must never be suggested.");
        }
        // assert target filtering excludes ordinary online players with no warning or freeze record. this invariant is part of the contract, not a suggestion for optimistic callers.
        if (!CommandCompletionEngine.complete("unwarn", new String[]{"B"}, console).isEmpty()
                || !CommandCompletionEngine.complete("warnings", new String[]{"B"}, console).isEmpty()
                || !CommandCompletionEngine.complete("clearwarnings", new String[]{"B"}, console).isEmpty()
                || !CommandCompletionEngine.complete("unfreeze", new String[]{"A"}, console).isEmpty()) {
            throw new IllegalStateException("Warning and unfreeze completion must include only players with actionable records/state.");
        }
        System.out.println("AzzamCore command-completion self-test passed (" + registered.size()
                + " registered commands; " + checked + " argument scenarios; console/player/permission filtering checked).");
    }

    private static Scenario s(String command, String[] args, String... expected) {
        return new Scenario(command, args, List.of(expected));
    }

    private record Scenario(String command, String[] args, List<String> expected) {}

    private static final class TestContext implements CommandCompletionEngine.Context {
        private final boolean console;
        private final boolean permissions;
        private final Set<String> grantedPermissions;
        private TestContext(boolean console, boolean permissions) { this(console, permissions, Set.of()); }
        // allow a VIP+-only permission fixture without granting MOD-only permissions implicitly.
        private TestContext(boolean console, boolean permissions, Set<String> grantedPermissions) {
            this.console = console;
            this.permissions = permissions;
            this.grantedPermissions = Set.copyOf(grantedPermissions);
        }
        @Override public boolean console() { return console; }
        @Override public boolean has(String permission) { return permissions || grantedPermissions.contains(permission); }
        @Override public List<String> players() { return List.of("Alice", "Bob"); }
        // fixture distinguishes all online payment recipients from the narrower staff-moderatable list. the test exists so this particular failure does not get a second act.
        @Override public List<String> allOnlinePlayers() { return List.of("Alice", "Bob"); }
        @Override public List<String> mutedPlayers() { return List.of("Alice"); }
        // fixture warning/freeze state proves argument completion filters to actionable players.
        @Override public List<String> playersWithWarnings() { return List.of("Alice"); }
        @Override public List<String> frozenPlayers() { return List.of("Bob"); }
        @Override public List<String> muteDurations() { return List.of("5m", "1h", "1d"); }
        @Override public List<String> rankIds() { return List.of("default", "vip", "vipplus", "dev", "owner"); }
        @Override public List<String> premiumRanks() { return List.of("vip", "vipplus", "mvp", "mvpplus", "elite", "mythic"); }
        @Override public List<String> knownVouchers() { return List.of("ABCD-EFGH"); }
        @Override public List<String> availableVouchers() { return List.of("ABCD-EFGH"); }
        @Override public List<String> claimingVouchers() { return List.of("ABCD-EFGH"); }
        @Override public List<String> transactionIds() { return List.of("EX-123"); }
        @Override public List<String> pendingTransactions() { return List.of("EX-123"); }
        @Override public List<String> bannedProfiles() { return List.of("Alice"); }
        @Override public List<String> bannedIps() { return List.of("127.0.0.1"); }
        @Override public String currentExchangeRate() { return "1000000"; }
    }
}

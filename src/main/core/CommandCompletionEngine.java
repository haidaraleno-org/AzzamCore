package azzam.core;


import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/** Pure command-completion routing shared by Paper BasicCommand and the build-time exhaustive contract test. */
public final class CommandCompletionEngine {
    // keep deterministic suggestions for fictional identities and vanilla-style advancement names. fictional names are slippery input; I prefer one dull guard to a command-tree hallucination;
    private static final List<String> FICTIONAL_NAMES = List.of("Notch", "Herobrine", "Dinnerbone", "Null", "Steve", "Alex");
    private static final List<String> ADVANCEMENTS = List.of("Stone Age", "Getting an Upgrade", "Acquire Hardware", "Isn't It Iron Pick", "We Need to Go Deeper", "Cover Me with Diamonds", "A Terrible Fortress");
    private static final List<String> CHALLENGES = List.of("A Complete Catalogue", "Cover Me in Debris", "How Did We Get Here?");
    public interface Context {
        boolean console();
        boolean has(String permission);
        List<String> players();
        // payment completion uses all online recipients, not only moderation targets. I keep those lists separate; a transfer recipient is not a suspect.
        default List<String> allOnlinePlayers() { return players(); }
        List<String> mutedPlayers();
        // warning and unfreeze completion returns only players staff can actually act on. a green suggestion with no valid action behind it is bogus autocomplete; dangling commands are UI bullshit, not help.
        List<String> playersWithWarnings();
        List<String> frozenPlayers();
        List<String> muteDurations();
        List<String> rankIds();
        List<String> premiumRanks();
        List<String> knownVouchers();
        List<String> availableVouchers();
        List<String> claimingVouchers();
        List<String> transactionIds();
        List<String> pendingTransactions();
        List<String> bannedProfiles();
        List<String> bannedIps();
        String currentExchangeRate();
    }

    private CommandCompletionEngine() {}

    public static List<String> complete(String command, String[] args, Context context) {
        // Paper may call suggest with no tokens after a trailing command-space; treat it as an empty first argument. that empty token is real input, not a typo I can wish away.
        if (args == null || args.length == 0) args = new String[]{""};
        List<String> values = new ArrayList<>();
        switch (command.toLowerCase(Locale.ROOT)) {
            case "gems" -> {
                if (args.length == 1) values.addAll(List.of("balance", "exchange", "ranks", "rankshop", "shop"));
            }
            case "exchangegems" -> {
                if (args.length == 1) values.addAll(List.of("1", "5", "10", "25", "50", "100", "250", "500", "1000", "5000", "10000", "50000", "100000", "250000", "500000", "1000000"));
            }
            // never expose voucher bearer codes through tab completion. I would not put a redeemable secret on the world's easiest clipboard.
            case "redeem" -> { return List.of(); }
            case "daily", "weekly" -> {
                if (args.length == 1) values.addAll(List.of("claim", "info"));
            }
            // /playtime takes no arguments; /seen suggests online names without enumerating offline accounts. autocomplete is not a license to turn a small convenience into an account census.
            case "playtime", "vault", "quests", "achievements", "spawn", "rtp", "passive" -> { return List.of(); }
            // only MOD+ receive suggestions for the custom /fly speed subcommand and its 1-10 values. autocomplete follows the same staff boundary as execution; I do not advertise a control the player cannot use.
            case "fly" -> {
                if (!context.has("azzamcore.fly.speed")) return List.of();
                if (args.length == 1) values.add("speed");
                else if (args.length == 2 && args[0].equalsIgnoreCase("speed"))
                    values.addAll(List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "reset"));
            }
            // /bank exposes its GUI by default and completes the optional balance/deposit/withdraw shortcuts. I keep the first token simple so the useful actions are discoverable without a wall of syntax.
            case "bank" -> {
                if (args.length == 1) values.addAll(List.of("balance", "deposit", "withdraw", "transfer"));
                else if (args.length == 2 && args[0].equalsIgnoreCase("transfer")) values.addAll(context.allOnlinePlayers());
                else if (args.length == 3 && args[0].equalsIgnoreCase("transfer")) values.addAll(List.of("1000", "5000", "10000", "25000", "50000", "100000"));
                else if (args.length == 2 && (args[0].equalsIgnoreCase("deposit") || args[0].equalsIgnoreCase("withdraw")))
                    values.addAll(List.of("1000", "5000", "10000", "25000", "50000", "100000"));
            }
            // /dropcash suggests common whole-Rupiah voucher values without exposing another player's data. the helper suggests amounts, not somebody else's account.
            case "dropcash" -> {
                if (args.length == 1) values.addAll(List.of("100", "500", "1000", "5000", "10000", "25000", "50000"));
            }
            // /paycash suggests every online player, then safe common transfer amounts. this is a recipient list, not a staff-target list; I keep the two filters apart.
            case "paycash" -> {
                if (args.length == 1) values.addAll(context.allOnlinePlayers());
                else if (args.length == 2) values.addAll(List.of("100", "500", "1000", "5000", "10000", "25000"));
            }
            case "seen" -> { if (context.has("azzamcore.seen") && args.length == 1) values.addAll(context.players()); }
            case "mute" -> {
                if (!context.has("azzamcore.mute")) return List.of();
                if (args.length == 1) values.addAll(context.players());
                else if (args.length == 2) values.addAll(context.muteDurations());
                else if (args.length >= 3) values.addAll(reasons());
            }
            case "unmute" -> {
                if (!context.has("azzamcore.unmute")) return List.of();
                if (args.length == 1) values.addAll(context.mutedPlayers());
                else if (args.length >= 2) values.addAll(reasons());
            }
            case "kick" -> {
                if (!context.has("azzamcore.kick")) return List.of();
                if (args.length == 1) values.addAll(context.players());
                else if (args.length >= 2) values.addAll(reasons());
            }
            case "tempban", "temp-ban" -> {
                if (!context.has("azzamcore.tempban")) return List.of();
                if (args.length == 1) values.addAll(context.players());
                else if (args.length == 2) values.addAll(durations());
                else if (args.length >= 3) values.addAll(reasons());
            }
            case "ban" -> {
                if (!context.has("azzamcore.ban")) return List.of();
                if (args.length == 1) values.addAll(context.players());
                else if (args.length >= 2) values.addAll(reasons());
            }
            case "ban-ip" -> {
                if (!context.has("azzamcore.banip")) return List.of();
                if (args.length == 1) values.addAll(context.players());
                else if (args.length == 2) values.addAll(List.of("1h", "1d", "7d", "30d", "1w", "1m", "3m", "6m", "1y", "perm"));
                else if (args.length >= 3) values.addAll(reasons());
            }
            case "unban" -> {
                if (context.has("azzamcore.unban") && args.length == 1) values.addAll(context.bannedProfiles());
            }
            case "unban-ip" -> {
                if (context.has("azzamcore.unbanip") && args.length == 1) values.addAll(context.bannedIps());
            }
            case "warn" -> {
                if (!context.has("azzamcore.warn")) return List.of();
                if (args.length == 1) values.addAll(context.players());
                else if (args.length >= 2) values.addAll(reasons());
            }
            case "unwarn", "warnings", "clearwarnings", "freeze", "unfreeze" -> {
                String normalized = command.toLowerCase(Locale.ROOT);
                String permission = switch (normalized) {
                    case "unwarn" -> "azzamcore.unwarn";
                    case "warnings" -> "azzamcore.warnings";
                    case "clearwarnings" -> "azzamcore.clearwarnings";
                    default -> "azzamcore.freeze";
                };
                if (context.has(permission) && args.length == 1) {
                    // suggest only players with a warning record or active freeze. the filter saves staff a pointless click; I do not manufacture work for the moderation menu.
                    if (normalized.equals("unwarn") || normalized.equals("warnings") || normalized.equals("clearwarnings")) {
                        values.addAll(context.playersWithWarnings());
                    } else if (normalized.equals("unfreeze")) {
                        values.addAll(context.frozenPlayers());
                    } else {
                        values.addAll(context.players());
                    }
                }
            }
            case "clearchat" -> { /* no arguments */ }
            case "azzamcore" -> values.addAll(core(args, context));
            default -> { return List.of(); }
        }
        return filter(values, args);
    }

    private static List<String> core(String[] args, Context context) {
        if (args.length == 1) {
            // only full core admins see the administrative subcommands; MOD+ see only the permitted Mischief Protocol entry. I would rather omit a forbidden suggestion than teach somebody a command they are not allowed to run.
            List<String> values = new ArrayList<>();
            if (context.console() || context.has("azzamcore.admin")) {
                values.addAll(List.of("help", "rank", "rate", "shop-rate"));
                // only console receives the restricted routed economy and premium-kit payout subcommands. player autocomplete should not even hint that the console has a private money route. I keep the private money route off the player's command map.
                if (context.console()) values.addAll(List.of("eco-give", "kitpayout"));
                // quest-NPC placement is a DEV/console-only /azzamcore subcommand.
                if (context.console() || context.has("azzamcore.quest.manage")) values.add("quest");
                // expose staff-only NPC and Danger Zone management to permitted DEV senders and console.
                if (context.console() || context.has("azzamcore.npc.manage")) values.add("npc");
                if (context.console() || context.has("azzamcore.dangerzone.manage")) values.add("dangerzone");
                values.add("reload");
                if (context.has("azzamcore.debug")) values.add("debug");
                if (context.has("azzamcore.voucher.manage")) values.add("voucher");
                if (context.has("azzamcore.transaction.manage")) values.add("transaction");
                // the DEV+ bank-ledger administration is discoverable only with its dedicated permission.
                if (context.console() || context.has("azzamcore.bank.manage")) values.add("bank");
            }
            if (context.has("azzamcore.troll")) values.add("troll");
            return values;
        }
        String area = args[0].toLowerCase(Locale.ROOT);
        // separate player-target suggestions from fictional-name inputs and complete every Mischief Protocol branch at zero typed characters. Paper hands this callback a shape that does not map neatly to the prank syntax; the adapter keeps that oddity contained;
        if (area.equals("troll") && context.has("azzamcore.troll")) {
            List<String> actions = List.of("fakeop", "fakejoin", "fakeleave", "fakedeath", "fakecrash", "fakeadvancement", "fakechallenge", "fakechat", "fakewhisper", "fakeactionbar", "scare", "lightning");
            if (args.length == 2) return actions;
            if (args.length == 3) {
                String action = args[1].toLowerCase(Locale.ROOT);
                if (List.of("fakeop", "fakecrash", "fakeactionbar", "scare", "lightning", "fakewhisper").contains(action)) return context.allOnlinePlayers();
                if (List.of("fakejoin", "fakeleave", "fakedeath", "fakeadvancement", "fakechallenge", "fakechat").contains(action)) return FICTIONAL_NAMES;
            }
            if (args.length == 4) {
                String action = args[1].toLowerCase(Locale.ROOT);
                if (action.equals("fakedeath") || action.equals("fakewhisper")) return FICTIONAL_NAMES;
                if (action.equals("fakeadvancement")) return ADVANCEMENTS;
                if (action.equals("fakechallenge")) return CHALLENGES;
            }
            if (args.length == 5 && args[1].equalsIgnoreCase("fakewhisper")) return List.of();
        }
        if ((area.equals("eco-give") || area.equals("kitpayout")) && context.console()) {
            if (args.length == 2) return context.players();
            if (args.length == 3 && area.equals("kitpayout")) return List.of("vip", "vipplus", "mvp", "mvpplus", "elite", "mythic");
            if (args.length == 3 && area.equals("eco-give")) return List.of("1000", "5000", "10000", "50000", "100000", "1000000");
        }
        if (area.equals("rate")) {
            if (args.length == 2) return context.console() ? List.of("show", "set", "reset") : List.of("show");
            if (args.length == 3 && args[1].equalsIgnoreCase("set") && context.console()) return List.of("500000", "750000", "1000000", "1250000", "1500000");
        }
        if (area.equals("shop-rate")) {
            if (args.length == 2) return context.console() ? List.of("show", "set", "reset") : context.has("azzamcore.shoprate.manage") ? List.of("show", "set") : List.of("show");
            if (args.length == 3 && args[1].equalsIgnoreCase("set") && (context.has("azzamcore.shoprate.manage") || context.console())) return context.console() ? List.of("0", "0.01", "1", "10", "50", "90", "95", "99", "99.5", "100", "100.5", "101", "105", "110", "200", "1000", "1000000") : List.of("90", "95", "99", "99.5", "100", "100.5", "101", "105", "110");
        }
        // the admin bank interface supports player-specific and * / ** bulk targets, without leaking to non-DEV senders.
        if (area.equals("bank") && (context.console() || context.has("azzamcore.bank.manage"))) {
            if (args.length == 2) return List.of("balance", "info", "create", "delete", "set", "add", "remove", "reset");
            String action = args[1].toLowerCase(Locale.ROOT);
            if (args.length == 3 && List.of("info", "create", "delete").contains(action)) {
                // single-account actions must not suggest wildcard selectors that the command will reject. I would rather not teach users an argument the executor is guaranteed to slap away.
                return context.allOnlinePlayers();
            }
            if (args.length == 3 && List.of("balance", "set", "add", "remove", "reset").contains(action)) {
                List<String> targets = new ArrayList<>(context.allOnlinePlayers());
                targets.add("*");
                targets.add("**");
                return targets;
            }
            if (args.length == 4 && List.of("set", "add", "remove").contains(action))
                return List.of("100", "500", "1000", "5000", "10000", "25000", "50000", "100000", "500000", "1000000");
        }
        if (area.equals("debug") && context.has("azzamcore.debug") && args.length == 2) return List.of("status", "on", "off");
        // nPC completion now exposes the unique public references used by spawn/remove commands. a duplicate reference would make removal ambiguous, and staff already have enough archaeology to do;
        if (area.equals("npc") && (context.console() || context.has("azzamcore.npc.manage"))) {
            // console can remove NPCs globally but cannot spawn one because spawning needs a player's current location. without a player location, the spawn command would need to invent a world and a coordinate; no thanks.
            if (args.length == 2) return context.console() ? List.of("remove") : List.of("spawn", "remove");
            if (args.length == 3 && args[1].equalsIgnoreCase("spawn") && !context.console()) return List.of("banker", "town-steward", "prospector", "guard");
            if (args.length == 3 && args[1].equalsIgnoreCase("remove")) return List.of("banker", "town-steward", "prospector", "guard", "all");
        }
        // the DEV can inspect/control the Danger Zone and request a clickable center-teleport interaction. I expose the tool only to its owner; the live coordinates remain out of casual autocomplete.
        if (area.equals("dangerzone") && (context.console() || context.has("azzamcore.dangerzone.manage"))) {
            if (args.length == 2) return List.of("status", "start", "stop", "teleport");
            if (args.length == 3 && args[1].equalsIgnoreCase("teleport")) return List.of("confirm");
        }
        // quest setup suggestions use the named NPC references rather than generic questline keys. I expose the reference staff actually type, not an internal label that belongs in storage.
        if (area.equals("quest") && (context.console() || context.has("azzamcore.quest.manage"))) {
            if (args.length == 2) return List.of("npc");
            if (args.length == 3 && args[1].equalsIgnoreCase("npc")) return List.of("set");
            if (args.length == 4 && args[1].equalsIgnoreCase("npc") && args[2].equalsIgnoreCase("set")) return List.of("town-steward", "prospector", "guard");
        }
        if (area.equals("rank")) {
            if (args.length == 2) {
                List<String> values = new ArrayList<>(List.of("list", "benefits"));
                if (context.has("azzamcore.rank.audit")) values.add("audit");
                return values;
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("benefits")) return context.rankIds();
        }
        if (area.equals("voucher") && context.has("azzamcore.voucher.manage")) {
            if (args.length == 2) return context.console() ? List.of("give", "issue", "info", "revoke", "resolve") : List.of("give", "issue", "info", "revoke");
            if (args.length == 3 && args[1].equalsIgnoreCase("give")) { List<String> targets = new ArrayList<>(context.allOnlinePlayers()); targets.add("*"); targets.add("**"); return targets; }
            if (args.length == 4 && args[1].equalsIgnoreCase("give")) return List.of("cash-voucher", "rank-voucher", "gems-voucher", "crate-key-voucher", "reward-voucher");
            if (args.length == 5 && args[1].equalsIgnoreCase("give") && args[3].equalsIgnoreCase("rank-voucher")) return context.premiumRanks();
            if (args.length == 5 && args[1].equalsIgnoreCase("give") && args[3].equalsIgnoreCase("crate-key-voucher")) return List.of("basic:1", "royal:1", "mythic:1");
            if (args.length == 5 && args[1].equalsIgnoreCase("give") && args[3].equalsIgnoreCase("reward-voucher")) return List.of("starter-supplies", "builder-pack");
            if (args.length == 5 && args[1].equalsIgnoreCase("give") && (args[3].equalsIgnoreCase("cash-voucher") || args[3].equalsIgnoreCase("gems-voucher"))) return List.of("1000", "5000", "10000", "50000", "100000");
            if (args.length == 3 && args[1].equalsIgnoreCase("issue")) return List.of("rupiah", "gems", "rank", "crate-key", "reward");
            if (args.length == 4 && args[1].equalsIgnoreCase("issue") && args[2].equalsIgnoreCase("crate-key")) return List.of("basic", "royal", "mythic");
            if (args.length == 5 && args[1].equalsIgnoreCase("issue") && args[2].equalsIgnoreCase("crate-key")) return List.of("1", "2", "3", "5", "10");
            if (args.length == 4 && args[1].equalsIgnoreCase("issue") && args[2].equalsIgnoreCase("reward")) return List.of("starter-supplies", "builder-pack");
            if (args.length == 4 && args[1].equalsIgnoreCase("issue") && args[2].equalsIgnoreCase("rank")) return context.premiumRanks();
            if (args.length == 4 && args[1].equalsIgnoreCase("issue") && args[2].equalsIgnoreCase("gems")) return List.of("1", "5", "10", "25", "50", "100", "500", "1000");
            if (args.length == 4 && args[1].equalsIgnoreCase("issue") && args[2].equalsIgnoreCase("rupiah")) return List.of("10000", "50000", "100000", "500000", "1000000");
            if (args.length == 5 && args[1].equalsIgnoreCase("issue")) {
                List<String> suggestions = new ArrayList<>(List.of("30s", "15min", "1h", "1d", "1w", "1m", "1y", "perm"));
                if (args[2].equalsIgnoreCase("rank") && context.console()) { suggestions.add("force"); suggestions.add("downgrade"); }
                return suggestions;
            }
            if (args.length == 6 && args[1].equalsIgnoreCase("issue") && args[2].equalsIgnoreCase("rank") && context.console()) return List.of("force", "downgrade");
            if (args.length == 3 && args[1].equalsIgnoreCase("info")) return context.knownVouchers();
            if (args.length == 3 && args[1].equalsIgnoreCase("revoke")) return context.availableVouchers();
            if (args.length == 3 && args[1].equalsIgnoreCase("resolve") && context.console()) return context.claimingVouchers();
            if (args.length == 4 && args[1].equalsIgnoreCase("resolve") && context.console()) return List.of("redeemed", "available");
        }
        if (area.equals("transaction") && context.has("azzamcore.transaction.manage")) {
            if (args.length == 2) return context.console() ? List.of("status", "resolve") : List.of("status");
            if (args.length == 3 && args[1].equalsIgnoreCase("status")) return context.transactionIds();
            if (args.length == 3 && args[1].equalsIgnoreCase("resolve") && context.console()) return context.pendingTransactions();
            if (args.length == 4 && args[1].equalsIgnoreCase("resolve") && context.console()) return List.of("delivered", "refund", "refunded");
        }
        return List.of();
    }

    private static List<String> durations() {
        return List.of("30m", "1h", "6h", "12h", "1d", "3d", "7d", "14d", "30d", "1w", "1m", "3m", "6m", "1y");
    }

    private static List<String> reasons() {
        return List.of("Spam", "Advertising", "Harassment", "Inappropriate language", "Scamming", "Griefing", "Rule violation");
    }

    private static List<String> filter(Collection<String> values, String[] args) {
        String partial = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return values.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(partial))
                .distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }
}

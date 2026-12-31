package azzam.core.util;


import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
// adventure exposes TagResolver and Placeholder from the resolver package, matching the Paper API dependency.
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shared visual-only MiniMessage parser for player-facing AzzamCore messages and item labels. */
public final class MiniMessageText {
    // only allow visual text formatting in configurable chat; click/hover tags stay disabled for user-supplied values. formatting is decoration, not permission to smuggle actions into a player's chat message.
    private static final TagResolver FORMAT_TAGS = TagResolver.builder()
            .resolver(StandardTags.color())
            .resolver(StandardTags.decorations())
            .resolver(StandardTags.gradient())
            .resolver(StandardTags.rainbow())
            .resolver(StandardTags.reset())
            .resolver(StandardTags.newline())
            .build();
    private static final MiniMessage MINI_MESSAGE = MiniMessage.builder().tags(FORMAT_TAGS).build();
    private static final Pattern LEGACY_CODE = Pattern.compile("(?i)[&§]([0-9a-fk-or])");
    private static final Pattern TAG_NAME = Pattern.compile("<([A-Za-z][A-Za-z0-9_-]*)(?=[:>])");
    // accept common HTML-style line breaks and normalize them to MiniMessage's supported newline tag.
    private static final Pattern HTML_BREAK = Pattern.compile("(?i)<br\\s*/?>");
    private static final Map<Character, String> LEGACY_TAGS = Map.ofEntries(
            Map.entry('0', "black"), Map.entry('1', "dark_blue"), Map.entry('2', "dark_green"),
            Map.entry('3', "dark_aqua"), Map.entry('4', "dark_red"), Map.entry('5', "dark_purple"),
            Map.entry('6', "gold"), Map.entry('7', "gray"), Map.entry('8', "dark_gray"),
            Map.entry('9', "blue"), Map.entry('a', "green"), Map.entry('b', "aqua"),
            Map.entry('c', "red"), Map.entry('d', "light_purple"), Map.entry('e', "yellow"),
            Map.entry('f', "white"), Map.entry('k', "obfuscated"), Map.entry('l', "bold"),
            Map.entry('m', "strikethrough"), Map.entry('n', "underlined"), Map.entry('o', "italic"),
            Map.entry('r', "reset")
    );
    // this list mirrors the visual-only resolver above, keeping interactive and data tags out of config text.
    private static final Set<String> MINI_MESSAGE_TAGS = Set.of(
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray", "grey",
            "dark_gray", "dark_grey", "blue", "green", "aqua", "red", "light_purple", "yellow", "white", "obfuscated",
            // use MiniMessage's documented aliases so compact tags such as <b>, <em>, <u>, <st>, <obf>, and <r> parse correctly.
            "bold", "b", "strikethrough", "st", "underlined", "u", "italic", "em", "i", "obf",
            "reset", "r", "color", "colour", "c", "gradient", "rainbow", "newline", "br"
    );
    private MiniMessageText() {}

    /** normalize legacy color codes, then render through MiniMessage while preserving literal command placeholders. */
    public static Component parse(String input) {
        if (input == null || input.isEmpty()) return Component.empty();
        String normalized = HTML_BREAK.matcher(toMiniMessage(input)).replaceAll("<newline>");
        Matcher tags = TAG_NAME.matcher(normalized);
        Set<String> placeholders = new HashSet<>();
        while (tags.find()) {
            String name = tags.group(1);
            if (!MINI_MESSAGE_TAGS.contains(name.toLowerCase(java.util.Locale.ROOT))) placeholders.add(name);
        }
        TagResolver.Builder resolver = TagResolver.builder();
        placeholders.forEach(name -> resolver.resolver(Placeholder.unparsed(name, "<" + name + ">")));
        try {
            return MINI_MESSAGE.deserialize(normalized, resolver.build());
        } catch (RuntimeException malformedMiniMessage) {
            // malformed configurable tags no longer break a command or menu; preserve the text and legacy colors. config text can be ugly, but letting one bad tag crash an inventory would be an absurd trade.
            return LegacyComponentSerializer.legacySection().deserialize(toSectionCodes(input));
        }
    }

    /** route every formatted player-facing string through the same safe MiniMessage renderer. */
    public static void send(CommandSender sender, String input) {
        sender.sendMessage(parse(input));
    }

    private static String toSectionCodes(String input) {
        Matcher codes = LEGACY_CODE.matcher(input);
        StringBuffer converted = new StringBuffer(input.length());
        while (codes.find()) codes.appendReplacement(converted,
                Matcher.quoteReplacement("§" + codes.group(1).toLowerCase(java.util.Locale.ROOT)));
        codes.appendTail(converted);
        return converted.toString();
    }

    private static String toMiniMessage(String input) {
        Matcher codes = LEGACY_CODE.matcher(input);
        StringBuffer converted = new StringBuffer(input.length() + 16);
        while (codes.find()) {
            String tag = LEGACY_TAGS.get(Character.toLowerCase(codes.group(1).charAt(0)));
            codes.appendReplacement(converted, Matcher.quoteReplacement("<" + tag + ">"));
        }
        codes.appendTail(converted);
        return converted.toString();
    }
}

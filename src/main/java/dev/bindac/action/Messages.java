package dev.bindac.action;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/** Formatting shared by messages, alerts, and commands. */
public final class Messages {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private Messages() {
    }

    /** Renders a configured string, converting {@code &} colour codes. */
    public static Component color(String text) {
        return LEGACY.deserialize(text);
    }

    /** Fills message placeholders without expanding tokens contained in replacement text. */
    public static String fill(String template, String player, String mod, String mods) {
        StringBuilder result = new StringBuilder(template.length());
        int cursor = 0;
        while (cursor < template.length()) {
            if (template.startsWith("%player%", cursor)) {
                result.append(player);
                cursor += "%player%".length();
            } else if (template.startsWith("%mods%", cursor)) {
                result.append(mods);
                cursor += "%mods%".length();
            } else if (template.startsWith("%mod%", cursor)) {
                result.append(mod);
                cursor += "%mod%".length();
            } else {
                result.append(template.charAt(cursor++));
            }
        }
        return result.toString();
    }
}

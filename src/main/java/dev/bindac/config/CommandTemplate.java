package dev.bindac.config;

import java.util.regex.Pattern;

/**
 * Validation for the console commands run by {@code command-on-detect}.
 *
 * <p>These templates are dispatched as console, so anything substituted into them
 * inherits full server authority. Two separate checks keep that safe: the template
 * itself is validated once at config load, and every value substituted into it is
 * validated again at dispatch time. A value that fails is never silently repaired,
 * because a quietly altered name still names <em>somebody</em> and a mangled command
 * would then act on the wrong player.
 */
public final class CommandTemplate {
    /**
     * Vanilla usernames are {@code [A-Za-z0-9_]{3,16}}. Bedrock players arriving through
     * Geyser/Floodgate carry a configurable prefix (commonly {@code .}), and nickname
     * plugins can widen this further, so the dot and a slightly longer bound are allowed.
     * Whitespace and every command separator stay excluded, which is the property that
     * actually matters here.
     */
    private static final Pattern SAFE_ARGUMENT = Pattern.compile("[A-Za-z0-9_.\\-]{1,32}");

    /** Templates longer than this are rejected rather than truncated. */
    static final int MAX_TEMPLATE_LENGTH = 256;

    private CommandTemplate() {
    }

    /**
     * Checks one configured template.
     *
     * @return null if the template is usable, otherwise the reason it was rejected
     */
    public static String validate(String template) {
        if (template == null || template.isBlank()) {
            return "the command is empty";
        }
        if (stripLeadingSlash(template).isBlank()) {
            return "the command has no command name";
        }
        if (template.length() > MAX_TEMPLATE_LENGTH) {
            return "the command is longer than " + MAX_TEMPLATE_LENGTH + " characters";
        }
        // A newline would let one configured entry dispatch a second command, and the
        // NUL and section characters have both been used to smuggle text past parsers.
        for (int index = 0; index < template.length(); index++) {
            char character = template.charAt(index);
            if (character == '\n' || character == '\r') {
                return "the command contains a line break";
            }
            if (character == '\0' || character == '§') {
                return "the command contains a control or section character";
            }
        }
        return null;
    }

    /** Removes a leading slash so both {@code /ban} and {@code ban} behave the same. */
    public static String stripLeadingSlash(String template) {
        String trimmed = template.trim();
        return trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
    }

    /**
     * Whether a value may be substituted into a console command.
     *
     * <p>Rejects whitespace and separators, so a substituted value can never add or
     * shift an argument in the resulting command line.
     */
    public static boolean isSafeArgument(String value) {
        return value != null && SAFE_ARGUMENT.matcher(value).matches();
    }

}

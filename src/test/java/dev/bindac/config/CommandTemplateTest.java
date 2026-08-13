package dev.bindac.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandTemplateTest {
    @Test
    void ordinaryTemplatesAreAccepted() {
        assertNull(CommandTemplate.validate("ban %player% disallowed mod"));
        assertNull(CommandTemplate.validate("/kick %player%"));
    }

    @Test
    void emptyTemplatesAreRejected() {
        assertNotNull(CommandTemplate.validate(null));
        assertNotNull(CommandTemplate.validate(""));
        assertNotNull(CommandTemplate.validate("   "));
        assertNotNull(CommandTemplate.validate(" / "));
    }

    @Test
    void lineBreaksAreRejectedSoOneEntryCannotRunTwoCommands() {
        assertNotNull(CommandTemplate.validate("ban %player%\nop attacker"));
        assertNotNull(CommandTemplate.validate("ban %player%\rop attacker"));
    }

    @Test
    void parserSmugglingCharactersAreRejected() {
        assertNotNull(CommandTemplate.validate("ban %player%\0op attacker"));
        assertNotNull(CommandTemplate.validate("ban \u00a7cplayer"));
    }

    @Test
    void oversizedTemplatesAreRejected() {
        assertNotNull(CommandTemplate.validate("x".repeat(CommandTemplate.MAX_TEMPLATE_LENGTH + 1)));
        assertNull(CommandTemplate.validate("x".repeat(CommandTemplate.MAX_TEMPLATE_LENGTH)));
    }

    @Test
    void normalUsernamesAreSafeArguments() {
        assertTrue(CommandTemplate.isSafeArgument("Notch"));
        assertTrue(CommandTemplate.isSafeArgument("a_player-1"));
        // Floodgate prefixes Bedrock names with a dot.
        assertTrue(CommandTemplate.isSafeArgument(".BedrockUser"));
    }

    @Test
    void namesThatCouldRestructureACommandAreNotSafeArguments() {
        // The whole point: a space shifts every following argument by one position.
        assertFalse(CommandTemplate.isSafeArgument("two words"));
        assertFalse(CommandTemplate.isSafeArgument("player\nop attacker"));
        assertFalse(CommandTemplate.isSafeArgument(""));
        assertFalse(CommandTemplate.isSafeArgument(null));
        assertFalse(CommandTemplate.isSafeArgument("a".repeat(33)));
    }

    @Test
    void leadingSlashIsStrippedConsistently() {
        assertEquals("kick Notch", CommandTemplate.stripLeadingSlash("/kick Notch"));
        assertEquals("kick Notch", CommandTemplate.stripLeadingSlash("kick Notch"));
        assertEquals("kick Notch", CommandTemplate.stripLeadingSlash("  /kick Notch  "));
    }

}

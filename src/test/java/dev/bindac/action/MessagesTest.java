package dev.bindac.action;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MessagesTest {
    @Test
    void fillsEverySupportedPlaceholder() {
        assertEquals("Alex: Freecam [Freecam, Meteor]",
                Messages.fill("%player%: %mod% [%mods%]", "Alex", "Freecam", "Freecam, Meteor"));
    }

    @Test
    void doesNotExpandTokensInsideReplacementValues() {
        assertEquals("literal %mods% / Meteor",
                Messages.fill("%mod% / %mods%", "Alex", "literal %mods%", "Meteor"));
    }
}

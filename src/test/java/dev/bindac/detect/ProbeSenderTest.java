package dev.bindac.detect;

import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ProbeSenderTest {
    @Test
    void encodesTheSignFormatClientsExpect() {
        ProbeSheet sheet = ProbeSheet.create(List.of("key.freecam.toggle"), new Random(1));

        List<NBTCompound> messages = ProbeSender.encode(sheet)
                .getCompoundTagOrThrow("front_text")
                .getCompoundListTagOrThrow("messages").getTags();

        // The client rejects sign text that does not have exactly four lines.
        assertEquals(4, messages.size());
        List<NBTCompound> parts =
                messages.getFirst().getCompoundListTagOrThrow("extra").getTags();
        assertEquals(sheet.content().getFirst().size(), parts.size());
        for (int index = 0; index < parts.size(); index++) {
            NBTCompound part = parts.get(index);
            switch (sheet.content().getFirst().get(index)) {
                case ProbeSheet.Text text ->
                        assertEquals(text.value(), part.getStringTagValueOrNull("text"));
                case ProbeSheet.Keybind keybind ->
                        assertEquals(keybind.key(), part.getStringTagValueOrNull("keybind"));
                case ProbeSheet.Translation translation -> {
                    assertEquals(translation.key(), part.getStringTagValueOrNull("translate"));
                    assertEquals(translation.fallback(), part.getStringTagValueOrNull("fallback"));
                }
            }
        }
        // An empty line is still a valid text component.
        assertNotNull(messages.getLast().getStringTagOrNull("text"));
    }
}

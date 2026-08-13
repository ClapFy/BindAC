package dev.bindac.detect;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProbeSiteBuilderTest {
    @Test
    void reservesBuildHeightForTheSupportBlock() {
        assertEquals(-63, ProbeSiteBuilder.clampToSupportableY(-64, -64, 320));
        assertEquals(-63, ProbeSiteBuilder.clampToSupportableY(-100, -64, 320));
        assertEquals(319, ProbeSiteBuilder.clampToSupportableY(500, -64, 320));
        assertEquals(20, ProbeSiteBuilder.clampToSupportableY(20, -64, 320));
    }
}

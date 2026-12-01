package com.simon.harmonichackernews.settings

import kotlin.test.Test
import kotlin.test.assertEquals

class PaletteTintPreferencesTest {
    @Test
    fun switchingPalettesKeepsAllTintInputsAndStoredKeysTogether() {
        val keys = listOf(
            "vibrant|087|+143|-7|false|ignored" to "vibrant|87|143|-7|false",
            null to "default|100|110|0",
            "dominant|400|-5|-33|true" to "dominant|200|0|-20",
        )
        for ((input, expected) in keys + keys.asReversed()) {
            val parts = expected.split('|')
            assertEquals(expected, PaletteTintPreferences.normalizeConfigKey(input))
            assertEquals("$expected:worker-v4-kmpalette", PreviewTintPolicy.storedMode(input))
            assertEquals(parts[1].toInt(), PaletteTintPreferences.strength(input))
            assertEquals(parts[2].toInt(), PaletteTintPreferences.colorfulness(input))
            assertEquals(parts[3].toInt(), PaletteTintPreferences.tone(input))
            assertEquals(parts.size == 4, PaletteTintPreferences.avoidBackgroundColor(input))
        }
    }

    @Test
    fun normalizeConfigKeyUsesDefaultsForMissingAndInvalidParts() {
        assertEquals("default|100|110|0", PaletteTintPreferences.normalizeConfigKey(null))
        assertEquals("vibrant|100|110|0", PaletteTintPreferences.normalizeConfigKey("vibrant"))
        assertEquals(
            "default|100|110|0",
            PaletteTintPreferences.normalizeConfigKey("unknown|invalid||overflow"),
        )
    }

    @Test
    fun normalizeConfigKeyClampsEveryNumericPartAndIgnoresTrailingParts() {
        assertEquals(
            "dominant|200|0|20",
            PaletteTintPreferences.normalizeConfigKey("dominant|999|-5|999|ignored"),
        )
        assertEquals(
            "vibrant|87|143|-7",
            PaletteTintPreferences.normalizeConfigKey("vibrant|087|+143|-7"),
        )
    }

    @Test
    fun backgroundAvoidanceDefaultsOnForLegacyAndInvalidConfigs() {
        for (config in listOf(null, "vibrant", "dominant|100|110|0", "dominant|100|110|0|invalid")) {
            assertEquals(true, PaletteTintPreferences.avoidBackgroundColor(config))
        }
        val disabled = PaletteTintPreferences.configKey("vibrant", 87, 143, -7, false)
        assertEquals(false, PaletteTintPreferences.avoidBackgroundColor(disabled))
        assertEquals(disabled, PaletteTintPreferences.normalizeConfigKey(disabled))
        assertEquals("Vibrant, adjusted", PaletteTintPreferences.summary("vibrant|100|110|0|false"))
    }
}

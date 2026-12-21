package com.simon.harmonichackernews.settings

enum class StoryOpeningMode(val storedValue: String, val label: String) {
    Default("default", "Default"),
    Dissolve("dissolve", "Dissolve"),
    Drift("drift", "Drift"),
    Trace("trace", "Trace"),
    Bloom("bloom", "Bloom"),
    Glide("glide", "Glide"),
    Lift("lift", "Lift"),
    Expand("expand", "Expand");

    companion object {
        fun fromStored(value: String?): StoryOpeningMode =
            entries.firstOrNull { it.storedValue == value } ?: Default
    }
}

package com.simon.harmonichackernews.settings

import com.simon.harmonichackernews.data.ReadSource

enum class OpenPostAction(val label: String) {
    KeepAppearance("Keep appearance"), GrayOut("Gray out"), Hide("Hide")
}

enum class ScrollPastAction(val label: String) {
    DoNothing("Do nothing"), MarkRead("Mark as read"), GrayOut("Mark as read and gray out")
}

data class StoryReadBehavior(
    val opening: OpenPostAction = OpenPostAction.GrayOut,
    val scrolling: ScrollPastAction = ScrollPastAction.DoNothing,
    // Entries predating read sources retain their appearance when the new choices are edited.
    val legacyOpening: OpenPostAction = OpenPostAction.GrayOut,
) {
    fun dims(source: ReadSource): Boolean = when (source) {
        ReadSource.Opened -> opening == OpenPostAction.GrayOut
        ReadSource.ScrolledPast -> scrolling == ScrollPastAction.GrayOut
        ReadSource.Unknown -> legacyOpening == OpenPostAction.GrayOut
    }
}

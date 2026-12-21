package com.simon.harmonichackernews.ui.navigation

import androidx.compose.ui.geometry.Rect
import com.simon.harmonichackernews.navigation.MainNavigationStore
import com.simon.harmonichackernews.navigation.StoryDestination
import com.simon.harmonichackernews.settings.StoryOpeningMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoryOpeningTest {
    @Test
    fun onlyCustomModesShareTheListWithItsFullScreenDiscussion() {
        val navigation = MainNavigationStore()
        navigation.openStory(StoryDestination(42))
        val phone = mainNavigationScenePlan(navigation.state.value, isTwoPane = false)
        val split = mainNavigationScenePlan(navigation.state.value, isTwoPane = true)
        val external = mainNavigationScenePlan(navigation.state.value, false, phone.current.key.serial)
        assertNull(phone.storyOpeningRequest(StoryOpeningMode.Default))
        for (mode in StoryOpeningMode.entries - StoryOpeningMode.Default) {
            assertEquals(42, phone.storyOpeningRequest(mode)?.storyId)
            assertNull(split.storyOpeningRequest(mode))
            assertNull(external.storyOpeningRequest(mode))
        }
        navigation.openLinkedStory(StoryDestination(43))
        assertNull(mainNavigationScenePlan(navigation.state.value, false).storyOpeningRequest(StoryOpeningMode.Glide))
    }

    @Test
    fun imageClearsTheHeadlineBeforeFinishingItsTravel() {
        val source = Rect(24f, 520f, 336f, 680f)
        val destinations = listOf(
            Rect(12f, 16f, 348f, 216f) to Rect(12f, 216f, 348f, 276f),
            Rect(250f, 16f, 350f, 116f) to Rect(12f, 16f, 250f, 116f),
            Rect(10f, 16f, 110f, 116f) to Rect(110f, 16f, 348f, 116f),
        )
        for ((target, title) in destinations) {
            for (bloom in listOf(false, true)) {
                assertEquals(source, imageOpeningBounds(source, target, title, 0f, bloom))
                for (tick in 60..100) {
                    val image = imageOpeningBounds(source, target, title, tick / 100f, bloom)
                    assertTrue(!image.overlaps(title), "Image $image covers $title at $tick%")
                }
                assertEquals(target, imageOpeningBounds(source, target, title, 1f, bloom))
            }
        }
    }

    @Test
    fun articleAndCommentLinksKeepTheirNormalTransition() {
        for (destination in listOf(StoryDestination(1, showWebsite = true), StoryDestination(1, scrollToCommentId = 2))) {
            val navigation = MainNavigationStore()
            navigation.openStory(destination)
            val plan = mainNavigationScenePlan(navigation.state.value, isTwoPane = false)
            assertNull(plan.storyOpeningRequest(StoryOpeningMode.Expand))
        }
    }
}

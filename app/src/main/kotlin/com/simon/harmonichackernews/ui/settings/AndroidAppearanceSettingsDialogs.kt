package com.simon.harmonichackernews.ui.settings

import android.graphics.Bitmap
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.simon.harmonichackernews.settings.WelcomePreset
import com.simon.harmonichackernews.R
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.common.rememberAndroidHarmonicFilterColors

@Composable
fun AndroidWelcomeScreen(
    styleChooser: Boolean,
    onDismiss: () -> Unit,
) {
    val app = LocalHarmonicUiDependencies.current
    val presenter = remember(app) { AppearanceSettingsPresenter(app.settings) }
    LaunchedEffect(Unit) {
        app.aiModelDefaults.ensureInitialDefault()
    }
    val settings = presenter.snapshot
    WelcomeScreen(
        styleChooser = styleChooser,
        initialPreset = if (styleChooser) WelcomePreset.current(settings) else WelcomePreset.Expressive,
        storyPreferences = settings.story,
        commentPreferences = settings.comments,
        onApplyPreset = { preset ->
            presenter.applyWelcomePreset(preset)
            if (!styleChooser) app.launchState.completeWelcome()
            onDismiss()
        },
        filterButtonColors = rememberAndroidHarmonicFilterColors(),
        launcherIcon = { WelcomeLauncherIcon() },
    )
}

@Composable
private fun WelcomeLauncherIcon() {
    val context = LocalContext.current
    // Rasterize at the header's displayed size, so the animated layer stays sharp.
    val size = 114.dp
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    val bitmap = remember(context, sizePx) {
        requireNotNull(AppCompatResources.getDrawable(context, R.mipmap.ic_launcher))
            .toBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            .asImageBitmap()
    }

    Image(
        bitmap = bitmap,
        contentDescription = "Harmonic",
        modifier = Modifier
            .size(size)
            .clip(CircleShape),
    )
}

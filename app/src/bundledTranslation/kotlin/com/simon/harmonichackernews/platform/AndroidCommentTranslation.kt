package com.simon.harmonichackernews.platform

import android.app.Activity
import android.content.Context

internal fun androidCommentTranslation(context: Context, currentActivity: () -> Activity?): CommentTranslationService =
    MlKitCommentTranslation()

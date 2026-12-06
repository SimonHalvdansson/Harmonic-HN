package com.simon.harmonichackernews.platform

import android.content.Context
import com.google.firebase.dynamicloading.ComponentLoader
import com.google.mlkit.common.sdkinternal.MlKitContext

class InstalledCommentTranslation(context: Context) : CommentTranslationService by MlKitCommentTranslation() {
    init {
        // Revisit the lazy registrars that were unavailable when the base process started.
        MlKitContext.initializeIfNeeded(context).get(ComponentLoader::class.java).discoverComponents()
    }
}

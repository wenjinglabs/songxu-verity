package com.tungsten.fcl.activity

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** The signed engine contains the original artwork, including on first launch. */
internal object VerityCover {
    fun load(context: Context): ImageBitmap? = runCatching {
        context.assets.open("verity-cover.webp").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
    }.getOrNull()
}

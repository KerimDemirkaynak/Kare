package com.kare

import android.content.Context
import android.graphics.Bitmap

object ExtraOcr {
    const val available=false
    suspend fun <T> run(context:Context,block:suspend ((Bitmap,Boolean)->List<Fragment>)->T):T =
        error("Bu pakette Tesseract bulunmuyor.")
}

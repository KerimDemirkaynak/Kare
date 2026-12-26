package com.kare

import android.graphics.Bitmap
import android.graphics.Rect

fun demoPage(image: Bitmap): List<Balloon> {
    val fragments = listOf(
        Fragment("AGAIN.",Rect(765,879,949,925)),
        Fragment("LET’S",Rect(77,1154,241,1213)),
        Fragment("THE",Rect(804,708,906,754)),
        Fragment("TRAIN IS",Rect(744,765,969,812)),
        Fragment("LATE",Rect(791,823,925,870)),
        Fragment("WALK",Rect(74,1225,247,1280)),
        Fragment("TO THE",Rect(52,1290,270,1347)),
        Fragment("SEA!",Rect(87,1356,234,1417))
    )
    return Detector(image).detect(fragments,false).map {
        it.copy(translation=if(it.original.startsWith("THE")) "Tren yine gecikti." else "Hadi denize yürüyelim!")
    }
}

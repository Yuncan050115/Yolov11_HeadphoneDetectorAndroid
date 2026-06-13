package com.ourcraft.headphonedetector

import android.graphics.RectF

data class Detection(
    val label: String,
    val confidence: Float,
    val box: RectF
)

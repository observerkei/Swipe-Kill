package com.observerkei.swipekill.data

import android.graphics.drawable.Drawable

data class AppInfo(
    val packageName: String,
    val applicationName: String,
    val icon: Drawable?,
    val isSystemApplication: Boolean,
    val isInstalled: Boolean,
    val isManuallyAdded: Boolean = false,
    val killCount: Int = 0
)

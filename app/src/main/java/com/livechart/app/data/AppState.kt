package com.livechart.app.data

/** Whether the app is on screen; background work uses it to decide between a banner and a notification. */
object AppState {
    @Volatile
    var foreground: Boolean = false
}

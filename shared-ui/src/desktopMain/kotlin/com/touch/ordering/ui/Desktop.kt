package com.touch.ordering.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main() = application {
    Window(
        title = "E-Menu | Offline preview",
        onCloseRequest = ::exitApplication,
        state = rememberWindowState(width = 720.dp, height = 640.dp)
    ) {
        MenuPreview()
    }
}

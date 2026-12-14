package com.touch.ordering.ui

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/** An iOS host can present the same offline catalog without device enrollment. */
fun menuViewController(): UIViewController = ComposeUIViewController { MenuPreview() }

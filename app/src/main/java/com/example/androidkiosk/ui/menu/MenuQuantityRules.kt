package com.example.androidkiosk.ui.menu

import com.example.androidkiosk.model.MenuItem
import com.touch.ordering.MenuQuantityRules

// Keep the Firebase-annotated Android model out of common code.
fun MenuQuantityRules.resolveSize(item: MenuItem, requestedSize: String): String =
    resolveSize(item.sizes.keys, requestedSize)

fun MenuQuantityRules.effectivePrice(item: MenuItem, selectedSize: String): Double =
    effectivePrice(item.price, item.sizes[selectedSize]?.priceModifier ?: 0.0)

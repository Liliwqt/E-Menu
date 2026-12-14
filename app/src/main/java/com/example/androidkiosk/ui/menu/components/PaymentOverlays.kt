package com.example.androidkiosk.ui.menu.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import android.content.res.Configuration
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import com.example.androidkiosk.model.Order
import com.example.androidkiosk.model.PaymentMethod
import com.example.androidkiosk.ui.animation.MotionTokens
import com.example.androidkiosk.ui.menu.CartPresentation
import com.example.androidkiosk.ui.theme.LocalBackgroundTheme
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import com.example.androidkiosk.model.QrImageData
import com.example.androidkiosk.ui.menu.checkout.QrCheckoutState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

// ─────────────────────────────────────────────────────────
// Payment Method Selection Overlay
// ─────────────────────────────────────────────────────────

/** Payment method selection overlay with M3 enhancements. */
@Composable
fun PaymentMethodOverlay(
    order: Order,
    onDismiss: () -> Unit,
    onMethodSelected: (PaymentMethod) -> Unit,
    manualQrAvailable: Boolean = false
) {
    var isVisible by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { isVisible = true }

    fun animatedDismiss() {
        scope.launch {
            isVisible = false
            delay(250)
            onDismiss()
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Scrim
        AnimatedVisibility(
            visible = isVisible,
            enter = fadeIn(animationSpec = tween(0)),
            exit = fadeOut(animationSpec = tween(MotionTokens.DurationMedium1))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { }
                    )
            )
        }

        // Content card
        AnimatedVisibility(
            visible = isVisible,
            enter = fadeIn(tween(0)) + slideInVertically(
                initialOffsetY = { it / 8 },
                animationSpec = tween(MotionTokens.DurationMedium2, easing = MotionTokens.EasingEmphasizedDecelerate)
            ),
            exit = fadeOut(tween(MotionTokens.DurationMedium1)) + scaleOut(
                targetScale = 0.1f,
                transformOrigin = TransformOrigin(0.5f, 0.5f),
                animationSpec = tween(MotionTokens.DurationMedium2, easing = MotionTokens.EasingEmphasizedAccelerate)
            )
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val paymentConfig = LocalConfiguration.current
                val isPaymentPortrait = paymentConfig.orientation == Configuration.ORIENTATION_PORTRAIT
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth(if (isPaymentPortrait) 0.92f else 0.55f)
                        .fillMaxHeight(
                            if (!isPaymentPortrait) 0.85f
                            else if (paymentConfig.fontScale < 1.5f) 0.56f
                            else 0.82f
                        )
                        .clickable(enabled = false) { },
                    shape = MaterialTheme.shapes.extraLarge,
                    // No exterior drop shadow: on a dark scrim it reads as a glow rather
                    // than elevation. Matches the item detail and cart overlays.
                    elevation = 0.dp,
                    showFocusOutline = false
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                    ) {
                        // Header
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Select Payment Method",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold
                            )
                            IconButton(onClick = { animatedDismiss() }) {
                                Icon(Icons.Default.Close, contentDescription = "Close")
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Order summary bar
                        val payTheme = LocalBackgroundTheme.current
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Order #${order.orderNumber}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "₱${String.format(Locale.getDefault(), "%.2f", order.total)}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = payTheme.accentColor
                            )
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(
                            text = "How would you like to pay?",
                            style = MaterialTheme.typography.bodyLarge,
                            color = payTheme.secondaryTextColor
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        // Full-width choices are easier to scan and tap in portrait.
                        if (isPaymentPortrait) {
                            Column(
                                modifier = Modifier.fillMaxWidth().weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                PaymentOptionCard(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                                    icon = Icons.Default.QrCode2,
                                    title = "QR Ph payment",
                                    subtitle = "Exact amount · GCash and supported bank apps",
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    onClick = {
                                        scope.launch {
                                            isVisible = false
                                            delay(250)
                                            onMethodSelected(PaymentMethod.QR_CODE)
                                        }
                                    }
                                )
                                if (manualQrAvailable) PaymentOptionCard(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                                    icon = Icons.Default.QrCode2,
                                    title = "Manual QR",
                                    subtitle = "Pay now or later · staff verifies payment",
                                    accentColor = MaterialTheme.colorScheme.secondary,
                                    onClick = { onMethodSelected(PaymentMethod.MANUAL_QR) }
                                )
                                PaymentOptionCard(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                                    icon = Icons.Default.Storefront,
                                    title = "Pay at Counter",
                                    subtitle = "Pay with cash or card at the counter",
                                    accentColor = MaterialTheme.colorScheme.tertiary,
                                    onClick = {
                                        scope.launch {
                                            isVisible = false
                                            delay(250)
                                            onMethodSelected(PaymentMethod.COUNTER)
                                        }
                                    }
                                )
                            }
                        } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            PaymentOptionCard(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.QrCode2,
                                title = "QR Ph payment",
                                subtitle = "Exact amount · GCash and\nsupported bank apps",
                                accentColor = MaterialTheme.colorScheme.primary,
                                onClick = {
                                    scope.launch {
                                        isVisible = false
                                        delay(250)
                                        onMethodSelected(PaymentMethod.QR_CODE)
                                    }
                                }
                            )
                            if (manualQrAvailable) PaymentOptionCard(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.QrCode2,
                                title = "Manual QR",
                                subtitle = "Pay now or later · staff verifies payment",
                                accentColor = MaterialTheme.colorScheme.secondary,
                                onClick = { onMethodSelected(PaymentMethod.MANUAL_QR) }
                            )
                            PaymentOptionCard(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Storefront,
                                title = "Pay at Counter",
                                subtitle = "Pay with cash or card\nat the counter",
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                onClick = {
                                    scope.launch {
                                        isVisible = false
                                        delay(250)
                                        onMethodSelected(PaymentMethod.COUNTER)
                                    }
                                }
                            )
                        }

                        }


                    }
                }
            }
        }
    }
}

/** Payment option card with M3 press scale animation and ripple. */
@Composable
private fun PaymentOptionCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    // Spring-based press scale
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 800f),
        label = "paymentCardScale"
    )

    GlassCard(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = accentColor),
                onClick = onClick
            ),
        shape = MaterialTheme.shapes.large,
        backgroundColor = LocalBackgroundTheme.current.surfaceColor,
        borderColor = LocalBackgroundTheme.current.outlineColor,
        elevation = 0.dp
    ) {
        if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(imageVector = icon, contentDescription = null,
                    modifier = Modifier.size(36.dp), tint = accentColor)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall,
                        color = LocalBackgroundTheme.current.secondaryTextColor)
                }
            }
        } else Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(
                        LocalBackgroundTheme.current.surfaceContainerHigh,
                        MaterialTheme.shapes.extraLarge
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    modifier = Modifier.size(40.dp),
                    tint = accentColor
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = LocalBackgroundTheme.current.secondaryTextColor,
                lineHeight = 16.sp
            )
        }
    }
}

// ─────────────────────────────────────────────────────────
// QR Code Payment Overlay
// ─────────────────────────────────────────────────────────

/** Dynamic QR Ph payment. Completion comes only from provider verification. */
@Composable
fun QRPaymentOverlay(
    order: Order,
    state: QrCheckoutState,
    onRetry: () -> Unit,
    onRequestCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    var isVisible by remember { mutableStateOf(false) }
    var donePending by remember(order.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val awaiting = state as? QrCheckoutState.AwaitingPayment
    val qrImage = awaiting?.qrImage
    val qrBitmap = remember(qrImage) {
        qrImage?.let { source -> runCatching {
            val bytes = QrImageData.decode(source)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth in 1..2048 && bounds.outHeight in 1..2048)
            requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)).asImageBitmap()
        }.getOrNull() }
    }
    val isPaid = state is QrCheckoutState.Paid
    val isCancelPending = state is QrCheckoutState.CancelPending
    val isActive = state is QrCheckoutState.Active
    val errorMessage = when (state) {
        is QrCheckoutState.Failed -> state.message
        is QrCheckoutState.Closed -> state.message
        else -> null
    }
    val canRetry = state is QrCheckoutState.Failed && state.canRetry

    LaunchedEffect(Unit) { isVisible = true }

    fun animatedDismiss() {
        scope.launch { isVisible = false; delay(250); onDismiss() }
    }
    fun doneOnce() { if (!donePending) { donePending = true; animatedDismiss() } }
    fun closeOrCancel() {
        if (isActive) onRequestCancel() else animatedDismiss()
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(visible = isVisible, enter = fadeIn(tween(MotionTokens.DurationMedium1)),
            exit = fadeOut(tween(MotionTokens.DurationMedium1))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { })
        }
        AnimatedVisibility(visible = isVisible,
            enter = fadeIn(tween(MotionTokens.DurationMedium1)) + scaleIn(initialScale = 0.9f),
            exit = fadeOut(tween(MotionTokens.DurationMedium1)) + scaleOut(targetScale = 0.9f)) {
            val portrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
            val theme = LocalBackgroundTheme.current
            GlassCard(
                modifier = Modifier.fillMaxWidth(if (portrait) 0.92f else 0.55f)
                    .fillMaxHeight(if (portrait) 0.82f else 0.85f).clickable(enabled = false) { },
                shape = MaterialTheme.shapes.extraLarge, elevation = 0.dp, showFocusOutline = false
            ) {
                Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("QR Ph payment", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                        IconButton(onClick = { closeOrCancel() }, enabled = !isPaid && !isCancelPending) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel QR payment")
                        }
                    }
                    Text("Order #${order.orderNumber}", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = theme.primaryTextColor)
                    Spacer(Modifier.height(12.dp))
                    when {
                        isPaid -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("Payment confirmed", style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.ExtraBold, color = Color(0xFF2F6B45))
                            Spacer(Modifier.height(10.dp))
                            Text("Order #${order.orderNumber}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(CartPresentation.formatPrice(order.total), style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold, color = theme.accentColor)
                            Spacer(Modifier.height(12.dp))
                            Text("PayMongo confirmed this QR Ph payment. Your order has been sent to the branch.",
                                textAlign = TextAlign.Center, color = theme.secondaryTextColor)
                            Spacer(Modifier.height(20.dp))
                            Button(onClick = { doneOnce() }, Modifier.fillMaxWidth(0.85f).requiredHeight(52.dp)) {
                                Text("Done / Next customer", fontWeight = FontWeight.Bold)
                            }
                        }
                        errorMessage != null -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("QR payment unavailable", style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(8.dp))
                            Text(errorMessage, textAlign = TextAlign.Center, color = theme.secondaryTextColor)
                            Spacer(Modifier.height(20.dp))
                            if (canRetry) {
                                Button(onClick = onRetry) { Text("Try again") }
                            } else {
                                Button(onClick = { animatedDismiss() }) { Text("Close") }
                            }
                            Text("You can close this screen and choose Pay at Counter.",
                                style = MaterialTheme.typography.bodySmall, color = theme.secondaryTextColor)
                        }
                        isCancelPending || state is QrCheckoutState.Processing ||
                            state is QrCheckoutState.Starting || state is QrCheckoutState.Idle -> Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(Modifier.size(48.dp), color = theme.accentColor)
                            Spacer(Modifier.height(16.dp))
                            Text(when {
                                isCancelPending -> "Cancellation requested. Waiting for PayMongo to confirm the outcome. Please keep this screen open."
                                state is QrCheckoutState.Processing -> "Verifying payment. Please wait before placing another order."
                                else -> "Creating a secure, one-time QR Ph code…"
                            }, color = theme.secondaryTextColor, textAlign = TextAlign.Center)
                        }
                        awaiting != null -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(220.dp).clip(MaterialTheme.shapes.large).background(Color.White).padding(8.dp),
                                contentAlignment = Alignment.Center) {
                                if (qrBitmap != null) Image(bitmap = qrBitmap, contentDescription = "QR Ph code for order ${order.orderNumber}",
                                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                else Text("QR image could not be displayed. Payment remains pending.", textAlign = TextAlign.Center,
                                    color = Color.Black)
                            }
                            Text("Scan with GCash or any QR Ph-compatible banking app.", textAlign = TextAlign.Center,
                                color = theme.secondaryTextColor)
                            Text("Exact amount · one-time use · expires in 5 minutes", style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center, color = theme.secondaryTextColor)
                            if (qrImage != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(onClick = { scope.launch { saveQrImage(context, qrImage, order.orderNumber) } }) { Text("Save QR") }
                                    OutlinedButton(onClick = { scope.launch { shareQrImage(context, qrImage, order.orderNumber) } }) { Text("Share QR") }
                                }
                            }
                            Text("Waiting for verified payment…",
                                fontWeight = FontWeight.Bold, color = theme.primaryTextColor)
                        }
                        else -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(Modifier.size(48.dp), color = theme.accentColor)
                            Spacer(Modifier.height(16.dp))
                            Text("Creating a secure, one-time QR Ph code…",
                                color = theme.secondaryTextColor, textAlign = TextAlign.Center)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Amount to pay", color = theme.secondaryTextColor)
                    Text(CartPresentation.formatPrice(order.total), style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold, color = theme.accentColor)
                    Text("The order is created only after payment confirmation.",
                        style = MaterialTheme.typography.bodySmall, color = theme.secondaryTextColor, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────
// Pay at Counter Overlay
// ─────────────────────────────────────────────────────────

/** Counter payment overlay with M3 enhancements. */
@Composable
fun CounterPaymentOverlay(
    order: Order,
    isSubmitting: Boolean,
    isComplete: Boolean,
    mayBePending: Boolean = false,
    errorMessage: String? = null,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit
) {
    var isVisible by remember { mutableStateOf(false) }
    var actionPending by remember(order.id) { mutableStateOf(false) }
    var donePending by remember(order.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { isVisible = true }

    LaunchedEffect(actionPending, isSubmitting, isComplete, errorMessage) {
        if (!isSubmitting && !isComplete && errorMessage != null) actionPending = false
    }

    // Only Done can dismiss a confirmation. An unresolved order must keep its retry key.
    val blockDismissal = isSubmitting || actionPending || mayBePending || isComplete
    BackHandler(enabled = blockDismissal) { }

    fun submitOnce() {
        if (actionPending || !isVisible || isSubmitting || isComplete) return
        actionPending = true
        onSubmit()
    }

    fun animatedDismiss() {
        scope.launch {
            isVisible = false
            delay(250)
            onDismiss()
        }
    }

    fun doneOnce() {
        if (donePending) return
        donePending = true
        animatedDismiss()
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Scrim
        AnimatedVisibility(
            visible = isVisible,
            enter = fadeIn(animationSpec = tween(MotionTokens.DurationMedium1)),
            exit = fadeOut(animationSpec = tween(MotionTokens.DurationMedium1))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { }
                    )
            )
        }

        // Content
        AnimatedVisibility(
            visible = isVisible,
            enter = fadeIn(tween(MotionTokens.DurationMedium1, easing = MotionTokens.EasingEmphasizedDecelerate)) + scaleIn(
                initialScale = 0.85f,
                transformOrigin = TransformOrigin(0.5f, 0.5f),
                animationSpec = tween(MotionTokens.DurationMedium2, easing = MotionTokens.EasingEmphasizedDecelerate)
            ) + slideInVertically(
                initialOffsetY = { it / 10 },
                animationSpec = tween(MotionTokens.DurationMedium2, easing = MotionTokens.EasingEmphasizedDecelerate)
            ),
            exit = fadeOut(tween(MotionTokens.DurationMedium1)) + scaleOut(
                targetScale = 0.85f,
                transformOrigin = TransformOrigin(0.5f, 0.5f),
                animationSpec = tween(MotionTokens.DurationMedium2, easing = MotionTokens.EasingEmphasizedAccelerate)
            )
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val counterConfig = LocalConfiguration.current
                val isCounterPortrait = counterConfig.orientation == Configuration.ORIENTATION_PORTRAIT
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth(if (isCounterPortrait) 0.92f else 0.55f)
                        .fillMaxHeight(if (isCounterPortrait) 0.82f else 0.85f)
                        .clickable(enabled = false) { },
                    shape = MaterialTheme.shapes.extraLarge,
                    // No exterior drop shadow: on a dark scrim it reads as a glow rather
                    // than elevation. Matches the item detail and cart overlays.
                    elevation = 0.dp,
                    showFocusOutline = false
                ) {
                    // One bounded scroller keeps Retry reachable with enlarged text. Do not
                    // nest another vertical scroller inside the confirmation or error branch.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Header
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Pay at Counter",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold
                            )
                            IconButton(
                                onClick = { if (!actionPending && isVisible) animatedDismiss() },
                                enabled = !blockDismissal
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Close")
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Counter icon with M3 surface container
                        val counterTheme = LocalBackgroundTheme.current
                        Box(
                            modifier = Modifier
                                .size(64.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Storefront,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = counterTheme.primaryTextColor
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Order Number - prominent display
                        Text(
                            text = "Your Order Number",
                            style = MaterialTheme.typography.bodyMedium,
                            color = counterTheme.secondaryTextColor
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Box(
                            modifier = Modifier
                                .padding(horizontal = 40.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "#${order.orderNumber}",
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = counterTheme.primaryTextColor
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // No divider here: this panel's sections are separated by spacing alone.
                        // The line sat directly above "Total Amount" and read as an underline on
                        // the label once the sections were tightened, rather than as a divider.
                        // Total
                        Text(
                            text = "Total Amount",
                            style = MaterialTheme.typography.bodyMedium,
                            color = counterTheme.secondaryTextColor
                        )
                        Text(
                            text = "₱${String.format(Locale.getDefault(), "%.2f", order.total)}",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = counterTheme.accentColor
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        when {
                            isComplete -> Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Order submitted. Please proceed to the counter and pay with cash or card.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 19.sp,
                                    color = Color(0xFF2F6B45)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Show this order number to the staff: #${order.orderNumber}",
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                    color = counterTheme.secondaryTextColor
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Button(
                                    onClick = { doneOnce() },
                                    modifier = Modifier
                                        .fillMaxWidth(0.85f)
                                        .requiredHeight(48.dp),
                                    shape = MaterialTheme.shapes.large
                                ) {
                                    Text("Done / Next customer", fontWeight = FontWeight.Bold)
                                }
                            }
                            isSubmitting -> CircularProgressIndicator(
                                color = counterTheme.accentColor
                            )
                            else -> {
                                Text(
                                    text = errorMessage
                                        ?: "Submit the order, then proceed to the counter to complete payment.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    color = if (errorMessage == null) {
                                        counterTheme.secondaryTextColor
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                    lineHeight = 18.sp
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = { submitOnce() },
                                    modifier = Modifier.requiredHeight(48.dp),
                                    enabled = !actionPending
                                ) {
                                    Text(if (mayBePending) "Retry this order" else "SUBMIT ORDER")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

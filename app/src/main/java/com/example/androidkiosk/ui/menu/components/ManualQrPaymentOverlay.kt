package com.example.androidkiosk.ui.menu.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.androidkiosk.model.ManualPaymentQr
import com.example.androidkiosk.model.Order
import com.example.androidkiosk.model.PaymentStatus
import com.example.androidkiosk.model.QrImageData
import com.example.androidkiosk.ui.menu.OrderSubmissionState
import com.touch.ordering.ui.orderConfirmation
import kotlinx.coroutines.launch
import java.util.Locale

/** Static merchant destination, with truthful paid-now and pay-later order reports. */
@Composable
fun ManualQrPaymentOverlay(
    order: Order,
    qr: ManualPaymentQr,
    isCurrent: Boolean,
    state: OrderSubmissionState,
    onReportPaid: () -> Unit,
    onPayLater: () -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bitmap = remember(qr.imageData) {
        runCatching {
            val bytes = QrImageData.decode(qr.imageData)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth in 64..2048 && bounds.outHeight in 64..2048)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    val reported = state.paymentStatus == PaymentStatus.CUSTOMER_REPORTED_PAID.name
    val attempted = state.paymentStatus != null
    Dialog(
        onDismissRequest = { if (!state.isSubmitting && !state.isComplete && !attempted) onBack() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Surface(modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(0.94f).fillMaxHeight(0.92f),
            shape = MaterialTheme.shapes.extraLarge, tonalElevation = 0.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (state.isComplete) "Order submitted" else "Manual QR payment", style = MaterialTheme.typography.headlineSmall)
                Text("Order #${order.orderNumber} · ₱${String.format(Locale.US, "%.2f", order.total)}", style = MaterialTheme.typography.titleMedium)
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (state.isComplete) {
                        Text(if (reported) "Payment reported · awaiting staff verification" else "Unpaid · pay later at the counter",
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.orderConfirmation())
                        Text(if (reported) "Staff must check the actual payment before treating this order as paid. Keep your payment reference and show this order number to staff."
                            else "Your order is recorded. Show this order number to staff and pay at the counter.")
                    } else {
                        if (!attempted) {
                            Text(qr.label, style = MaterialTheme.typography.titleMedium)
                            Text("Check the recipient in your payment app and enter the exact total. E-Menu cannot verify payments made using this uploaded QR.")
                            if (isCurrent && bitmap != null) {
                                Image(bitmap, contentDescription = "Merchant payment QR for ${qr.label}", contentScale = ContentScale.Fit,
                                    modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f).background(Color.White).padding(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = { scope.launch { saveQrImage(context, qr.imageData, order.orderNumber) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Save QR") }
                                    OutlinedButton(onClick = { scope.launch { shareQrImage(context, qr.imageData, order.orderNumber) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Share QR") }
                                }
                            } else {
                                Text("This QR changed or is unavailable. If you already paid, ask staff to check your payment before paying again.")
                            }
                            Text("Choose “I’ve paid” only after completing payment. Choose “Pay later at the counter” to submit an unpaid order.")
                        }
                        if (state.isSubmitting) {
                            CircularProgressIndicator(Modifier.size(28.dp))
                            Text("Submitting order…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        state.errorMessage?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            if (reported || !attempted) {
                                Text("Do not pay again if you already sent money. Keep your payment reference for staff.")
                            }
                        }
                    }
                }
                if (state.isComplete) {
                    Button(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Done") }
                } else {
                    if (!attempted || reported) Button(onClick = onReportPaid,
                        enabled = !state.isSubmitting && ((isCurrent && bitmap != null) || attempted),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if (attempted) "Retry payment report" else "I’ve paid · submit for review") }
                    if (!attempted || !reported) OutlinedButton(onClick = onPayLater, enabled = !state.isSubmitting,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if (attempted) "Retry unpaid order" else "Pay later at the counter") }
                    if (!attempted) TextButton(onClick = onBack, enabled = !state.isSubmitting,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Back to payment choices") }
                }
            }
        }
    }
}

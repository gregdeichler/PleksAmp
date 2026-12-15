package com.amptv.plex.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

data class QrMatrixData(
    val size: Int,
    val bits: BooleanArray,
)

fun generateQrMatrix(content: String): QrMatrixData {
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 0,
    )
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
    val w = matrix.width
    val h = matrix.height
    val dim = maxOf(w, h)
    val bits = BooleanArray(dim * dim)
    for (y in 0 until h) {
        for (x in 0 until w) {
            bits[y * dim + x] = matrix.get(x, y)
        }
    }
    return QrMatrixData(size = dim, bits = bits)
}

@Composable
fun QrCodeCanvas(
    content: String,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 190.dp,
    moduleColor: Color = Color(0xFF0A0D14),
    quietZoneColor: Color = Color.White,
) {
    val qr = remember(content) {
        runCatching { generateQrMatrix(content) }.getOrNull()
    }
    Surface(
        modifier = modifier.size(sizeDp),
        shape = RoundedCornerShape(16.dp),
        color = quietZoneColor,
        border = BorderStroke(1.dp, Color(0x33000000)),
        shadowElevation = 12.dp,
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            if (qr != null && qr.size > 0) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cell = this.size.minDimension / qr.size.toFloat()
                    for (y in 0 until qr.size) {
                        for (x in 0 until qr.size) {
                            if (qr.bits[y * qr.size + x]) {
                                drawRect(
                                    color = moduleColor,
                                    topLeft = Offset(x * cell, y * cell),
                                    size = Size(cell + 0.5f, cell + 0.5f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

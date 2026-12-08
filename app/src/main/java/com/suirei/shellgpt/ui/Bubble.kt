package com.suirei.shellgpt.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Lebar ekor gelembung iOS. Isi gelembung diberi jarak tambahan selebar ini di sisi ekor. */
internal val TailWidth = 6.dp

/**
 * Gelembung bergaya iMessage: kotak membulat dengan ekor melengkung di sudut bawah, hanya pada pesan
 * terakhir dari satu pengirim. Ruang ekor selalu disisakan supaya lebar gelembung dalam satu rangkaian sama.
 */
internal class TailBubbleShape(
    private val radius: Dp,
    private val tailRight: Boolean,
    private val tail: Boolean,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val tw = with(density) { TailWidth.toPx() }
        val left = if (tailRight) 0f else tw
        val right = if (tailRight) size.width - tw else size.width
        val h = size.height
        val r = with(density) { radius.toPx() }.coerceAtMost(minOf(right - left, h) / 2f)
        val body = Path().apply { addRoundRect(RoundRect(left, 0f, right, h, CornerRadius(r))) }
        if (!tail) return Outline.Generic(body)

        val ear = Path().apply {
            if (tailRight) {
                moveTo(right - r, h)
                lineTo(size.width, h)
                quadraticBezierTo(right, h - r * 0.15f, right, h - r)
                lineTo(right - r, h - r)
            } else {
                moveTo(left + r, h)
                lineTo(0f, h)
                quadraticBezierTo(left, h - r * 0.15f, left, h - r)
                lineTo(left + r, h - r)
            }
            close()
        }
        return Outline.Generic(Path.combine(PathOperation.Union, body, ear))
    }
}

/**
 * Bentuk gelembung Expressive dalam satu rangkaian pesan dari pengirim yang sama: sudut yang bersambung
 * dengan gelembung sebelum/sesudahnya mengecil, sisanya bulat penuh (gaya pesan Material 3).
 */
internal fun groupedBubbleShape(radius: Dp, rightSide: Boolean, joinsAbove: Boolean, joinsBelow: Boolean): Shape {
    val small = 6.dp
    val top = if (joinsAbove) small else radius
    val bottom = if (joinsBelow) small else radius
    return if (rightSide) {
        RoundedCornerShape(topStart = radius, topEnd = top, bottomEnd = bottom, bottomStart = radius)
    } else {
        RoundedCornerShape(topStart = top, topEnd = radius, bottomEnd = radius, bottomStart = bottom)
    }
}

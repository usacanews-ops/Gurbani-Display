package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Pure Kotlin Multiplatform QR Code Encoder (Byte Mode, Version 2/3, ECC-L)
 * Renders a crisp, scannable QR code on Android & iOS with zero external dependencies.
 */
object QrCodeGenerator {

    fun encodeToMatrix(text: String): Array<BooleanArray> {
        val dataBytes = text.encodeToByteArray()
        // Version 3 (29x29 modules) holds up to 53 bytes at ECC-L — plenty for "http://192.168.1.100:51430"
        val version = if (dataBytes.size <= 32) 2 else 3
        val size = 17 + version * 4
        val dataCapacity = if (version == 2) 34 else 55
        val eccCount = if (version == 2) 10 else 15

        val bitStream = ArrayList<Int>(dataCapacity * 8)
        fun appendBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bitStream.add((value ushr i) and 1)
            }
        }

        // Byte mode indicator (0100) + 8-bit length
        appendBits(0b0100, 4)
        appendBits(dataBytes.size, 8)
        for (b in dataBytes) {
            appendBits(b.toInt() and 0xFF, 8)
        }
        // Terminator & byte alignment
        val maxBits = dataCapacity * 8
        appendBits(0, minOf(4, maxBits - bitStream.size))
        while (bitStream.size % 8 != 0) bitStream.add(0)

        val codewords = IntArray(dataCapacity)
        for (i in 0 until bitStream.size / 8) {
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bitStream[i * 8 + b]
            codewords[i] = v
        }
        val padBytes = intArrayOf(0xEC, 0x11)
        var padIdx = 0
        for (i in (bitStream.size / 8) until dataCapacity) {
            codewords[i] = padBytes[padIdx % 2]
            padIdx++
        }

        val ecc = computeReedSolomon(codewords, eccCount)
        val allCodewords = codewords + ecc

        val modules = Array(size) { BooleanArray(size) }
        val isFunction = Array(size) { BooleanArray(size) }

        fun setFunctionModule(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                modules[y][x] = dark
                isFunction[y][x] = true
            }
        }

        // Finder patterns + separators
        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    val dark = dist != 2 && dist <= 3
                    setFunctionModule(cx + dx, cy + dy, dark)
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // Alignment pattern (Version 2 & 3 both have one at size - 7, size - 7)
        val alignCenter = size - 7
        for (dy in -2..2) {
            for (dx in -2..2) {
                val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                setFunctionModule(alignCenter + dx, alignCenter + dy, dist != 1)
            }
        }

        // Timing patterns
        for (i in 8 until size - 8) {
            setFunctionModule(i, 6, i % 2 == 0)
            setFunctionModule(6, i, i % 2 == 0)
        }

        // Reserve format info areas
        for (i in 0..8) {
            if (!isFunction[8][i]) isFunction[8][i] = true
            if (!isFunction[i][8]) isFunction[i][8] = true
        }
        for (i in 0..7) {
            isFunction[8][size - 1 - i] = true
            isFunction[size - 1 - i][8] = true
        }
        setFunctionModule(8, size - 8, true)

        // Zigzag data placement with Mask 0 ((x + y) % 2 == 0)
        var bitIdx = 0
        val totalBits = allCodewords.size * 8
        var upward = true
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right--
            for (vert in 0 until size) {
                val y = if (upward) size - 1 - vert else vert
                for (j in 0..1) {
                    val x = right - j
                    if (!isFunction[y][x]) {
                        var dark = false
                        if (bitIdx < totalBits) {
                            val cw = allCodewords[bitIdx ushr 3]
                            dark = ((cw ushr (7 - (bitIdx and 7))) and 1) != 0
                            bitIdx++
                        }
                        if ((x + y) % 2 == 0) dark = !dark
                        modules[y][x] = dark
                    }
                }
            }
            upward = !upward
            right -= 2
        }

        // Format bits for ECC-L (01) + Mask 0 (000) -> 0x77C4
        val formatBits = 0x77C4
        for (i in 0..5) setFunctionModule(8, i, ((formatBits ushr i) and 1) != 0)
        setFunctionModule(8, 7, ((formatBits ushr 6) and 1) != 0)
        setFunctionModule(8, 8, ((formatBits ushr 7) and 1) != 0)
        setFunctionModule(7, 8, ((formatBits ushr 8) and 1) != 0)
        for (i in 9..14) setFunctionModule(14 - i, 8, ((formatBits ushr i) and 1) != 0)

        for (i in 0..7) setFunctionModule(size - 1 - i, 8, ((formatBits ushr i) and 1) != 0)
        for (i in 8..14) setFunctionModule(8, size - 15 + i, ((formatBits ushr i) and 1) != 0)

        return modules
    }

    private fun computeReedSolomon(data: IntArray, degree: Int): IntArray {
        val gen = IntArray(degree + 1)
        gen[0] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in degree downTo 1) {
                gen[j] = gen[j - 1] xor gfMultiply(gen[j], root)
            }
            gen[0] = gfMultiply(gen[0], root)
            root = gfMultiply(root, 0x02)
        }

        val rem = IntArray(degree)
        for (b in data) {
            val factor = b xor rem[0]
            for (i in 0 until degree - 1) rem[i] = rem[i + 1]
            rem[degree - 1] = 0
            for (i in 0 until degree) {
                rem[i] = rem[i] xor gfMultiply(gen[i + 1], factor)
            }
        }
        return rem
    }

    private fun gfMultiply(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z
    }
}

@Composable
fun QrCodeCardView(
    url: String,
    size: Dp = 190.dp
) {
    val matrix = remember(url) { QrCodeGenerator.encodeToMatrix(url) }
    Box(
        modifier = Modifier
            .background(Color.White, RoundedCornerShape(16.dp))
            .border(2.dp, NavyDeep, RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val count = matrix.size
            val cell = this.size.width / count.toFloat()
            for (y in 0 until count) {
                for (x in 0 until count) {
                    if (matrix[y][x]) {
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(x * cell, y * cell),
                            size = Size(cell + 0.5f, cell + 0.5f)
                        )
                    }
                }
            }
        }
    }
}

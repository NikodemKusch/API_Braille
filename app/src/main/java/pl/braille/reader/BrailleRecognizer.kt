package pl.braille.reader

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

data class RecognitionResult(val text: String, val dotCount: Int)

/**
 * Rozpoznawanie Braille'a: (1) adaptacyjny próg, (2) wykrywanie kropek jako
 * spójnych obszarów z filtrowaniem kształtu, (3) odtworzenie siatki znaków z geometrii, (4) tłumaczenie.
 */
object BrailleRecognizer {
    private class Dot(val x: Double, val y: Double, val area: Int)

    fun recognize(bmp: Bitmap, lightOnDark: Boolean): RecognitionResult {
        val dots = detectDots(bmp, lightOnDark)
        if (dots.size < 2) return RecognitionResult("", dots.size)

        val d = medianNearestDistance(dots)          // odstęp między kropkami w komórce
        val pitch = 2.4 * d                          // odstęp między komórkami

        val remaining = dots.sortedBy { it.y }.toMutableList()
        val lines = mutableListOf<String>()
        while (remaining.isNotEmpty()) {
            val top = remaining.first().y
            val lineDots = remaining.filter { it.y <= top + 2.5 * d }
            remaining.removeAll(lineDots.toSet())
            val decoded = BrailleMapper.decode(lineToMasks(lineDots, top, d, pitch))
            if (decoded.isNotBlank()) {
                lines += decoded
            }
        }
        return RecognitionResult(lines.joinToString("\n"), dots.size)
    }

    private fun detectDots(bmp: Bitmap, invert: Boolean): List<Dot> {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h)
        val g = IntArray(w * h) {
            val c = px[it]
            ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000
        }
        // obraz całkowy do średniej lokalnej
        val iw = w + 1
        val integral = IntArray(iw * (h + 1))
        for (y in 0 until h) {
            var row = 0
            for (x in 0 until w) {
                row += g[y * w + x]
                integral[(y + 1) * iw + x + 1] = integral[y * iw + x + 1] + row
            }
        }
        val r = (minOf(w, h) / 16).coerceAtLeast(12)
        val mask = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val x0 = maxOf(0, x - r); val x1 = minOf(w, x + r + 1)
            val y0 = maxOf(0, y - r); val y1 = minOf(h, y + r + 1)
            val sum = integral[y1 * iw + x1] - integral[y0 * iw + x1] -
                integral[y1 * iw + x0] + integral[y0 * iw + x0]
            val mean = sum / ((x1 - x0) * (y1 - y0))
            val v = g[y * w + x]
            mask[y * w + x] = if (invert) v > mean + 12 else v < mean - 12
        }
        // spójne obszary (stos zamiast rekurencji)
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        val blobs = mutableListOf<Dot>()
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var sp = 0; stack[sp++] = start; seen[start] = true
            var area = 0; var sx = 0L; var sy = 0L
            var minX = w; var maxX = 0; var minY = h; var maxY = 0
            while (sp > 0) {
                val p = stack[--sp]; val px0 = p % w; val py0 = p / w
                area++; sx += px0; sy += py0
                if (px0 < minX) minX = px0
                if (px0 > maxX) maxX = px0
                if (py0 < minY) minY = py0
                if (py0 > maxY) maxY = py0
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = px0 + dx; val ny = py0 + dy
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                    val n = ny * w + nx
                    if (mask[n] && !seen[n]) { seen[n] = true; stack[sp++] = n }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            val aspect = bw.toDouble() / bh.toDouble()
            // Filtrujemy tylko obszary o proporcjach kropki (odrzuca linie, kreski i zwykły tekst drukowany)
            if (area >= 6 && aspect in 0.35..2.8) {
                blobs += Dot(sx.toDouble() / area, sy.toDouble() / area, area)
            }
        }
        if (blobs.isEmpty()) return blobs
        val med = blobs.map { it.area }.sorted()[blobs.size / 2]
        return blobs.filter { it.area in (med * 0.35).toInt()..(med * 2.8).toInt() }
    }

    private fun medianNearestDistance(dots: List<Dot>): Double {
        val nn = dots.map { a ->
            dots.filter { it !== a }.minOf { hypot(it.x - a.x, it.y - a.y) }
        }.sorted()
        return nn[nn.size / 2]
    }

    private fun cluster(values: List<Double>, gap: Double): List<Double> {
        val out = mutableListOf<Double>(); var group = mutableListOf<Double>()
        for (v in values.sorted()) {
            if (group.isNotEmpty() && v - group.last() > gap) { out += group.average(); group = mutableListOf() }
            group += v
        }
        if (group.isNotEmpty()) out += group.average()
        return out
    }

    private fun lineToMasks(dots: List<Dot>, top: Double, d: Double, pitch: Double): List<Int> {
        val cols = cluster(dots.map { it.x }, 0.5 * d)
        val starts = mutableListOf<Pair<Double, Int>>()   // (x lewej kolumny, liczba spacji przed)
        var prev = Double.NaN
        var i = 0
        while (i < cols.size) {
            val x = cols[i]
            var start = x; var spaces = 0
            if (!prev.isNaN()) {
                val n = ((x - prev) / pitch).roundToInt().coerceAtLeast(1)
                if (x - (prev + n * pitch) > 0.5 * d) start = x - d   // komórka tylko z kropkami 4-5-6
                spaces = n - 1
            }
            var used = 1
            if (start == x && i + 1 < cols.size && cols[i + 1] - x < 1.2 * d) used = 2
            starts += start to spaces
            prev = start; i += used
        }
        val masks = IntArray(starts.size)
        for (dot in dots) {
            val row = ((dot.y - top) / d).roundToInt().coerceIn(0, 2)
            for ((idx, s) in starts.withIndex()) {
                val col = when {
                    abs(dot.x - s.first) < 0.5 * d -> 0
                    abs(dot.x - (s.first + d)) < 0.5 * d -> 1
                    else -> continue
                }
                masks[idx] = masks[idx] or (1 shl (col * 3 + row)); break
            }
        }
        val result = mutableListOf<Int>()
        for ((idx, s) in starts.withIndex()) {
            repeat(s.second) { result += 0 }
            result += masks[idx]
        }
        return result
    }
}

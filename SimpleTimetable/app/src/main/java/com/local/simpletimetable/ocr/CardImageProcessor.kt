package com.local.simpletimetable.ocr

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min

data class CardRegion(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val line1Top: Int,      // relative to card top
    val line1Bottom: Int,   // relative to card top
    val line2Top: Int?,     // relative to card top, null if bottom cropped off
    val line2Bottom: Int?,
) {
    val width: Int get() = right - left + 1
    val height: Int get() = bottom - top + 1
}

data class GrayscaleImage(
    val width: Int,
    val height: Int,
    val grays: ByteArray, // unsigned 0..255 (0=black text, 255=white background)
    val erasedIconCount: Int = 0,
)

data class ExtractedCardBitmaps(
    val region: CardRegion,
    val bodyBitmap: Bitmap,
    val headerBitmap: Bitmap?,
    val footerBitmap: Bitmap?,
)

/**
 * Pure pixel-based detector for colored rounded course cards containing light or dark horizontal divider lines.
 * Isolates each card's middle body region (below line 1, above line 2), converts white-on-color text
 * into crisp black-on-white, and removes leading row icons (book, person, clock, pin) before OCR.
 */
object CardImageProcessor {

    fun extractCardsFromBitmap(source: Bitmap): List<ExtractedCardBitmaps> {
        val w = source.width
        val h = source.height
        if (w < 100 || h < 100) return emptyList()

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val regions = detectCardRegions(pixels, w, h)
        if (regions.isEmpty()) return emptyList()

        return regions.mapNotNull { region ->
            val padX = max(4, (region.width * 0.014f).toInt())
            val padY = max(4, (region.height * 0.010f).toInt())

            val bodyLeft = (region.left + padX).coerceIn(0, w - 1)
            val bodyRight = (region.right - padX).coerceIn(bodyLeft, w - 1)
            val bodyTop = (region.top + region.line1Bottom + padY).coerceIn(0, h - 1)
            val bodyBottom = if (region.line2Top != null) {
                (region.top + region.line2Top - padY).coerceIn(bodyTop, h - 1)
            } else {
                (region.bottom - max(padY, (region.height * 0.04f).toInt())).coerceIn(bodyTop, h - 1)
            }

            if (bodyRight - bodyLeft < 80 || bodyBottom - bodyTop < 40) return@mapNotNull null

            val bodyGray = renderWhiteTextRegion(
                pixels = pixels,
                imgW = w,
                left = bodyLeft,
                top = bodyTop,
                right = bodyRight,
                bottom = bodyBottom,
                eraseLeadingIcons = true,
                borderPad = 28,
            )

            val headerTop = (region.top + padY).coerceIn(0, h - 1)
            val headerBottom = (region.top + region.line1Top - padY).coerceIn(headerTop, h - 1)
            val headerBitmap = if (headerBottom - headerTop >= 20) {
                val g = renderWhiteTextRegion(
                    pixels = pixels,
                    imgW = w,
                    left = bodyLeft,
                    top = headerTop,
                    right = bodyRight,
                    bottom = headerBottom,
                    eraseLeadingIcons = false,
                    borderPad = 20,
                )
                grayscaleToBitmap(g, minTargetWidth = 900)
            } else null

            // Footer only crops the right half (where 必修 / 专业课 / 基础理论必修课 badges sit),
            // skipping the white-background 日历 / 大纲 buttons on the left.
            val footerBitmap = if (region.line2Bottom != null) {
                val fTop = (region.top + region.line2Bottom + padY).coerceIn(0, h - 1)
                val fBottom = (region.bottom - padY).coerceIn(fTop, h - 1)
                val fLeft = (region.left + (region.width * 0.45f).toInt()).coerceIn(bodyLeft, bodyRight)
                if (fBottom - fTop >= 20 && bodyRight - fLeft >= 60) {
                    val g = renderWhiteTextRegion(
                        pixels = pixels,
                        imgW = w,
                        left = fLeft,
                        top = fTop,
                        right = bodyRight,
                        bottom = fBottom,
                        eraseLeadingIcons = false,
                        borderPad = 20,
                    )
                    grayscaleToBitmap(g, minTargetWidth = 500)
                } else null
            } else null

            ExtractedCardBitmaps(
                region = region,
                bodyBitmap = grayscaleToBitmap(bodyGray, minTargetWidth = 1080),
                headerBitmap = headerBitmap,
                footerBitmap = footerBitmap,
            )
        }
    }

    /**
     * Detects all colored course card rectangles that contain light or dark horizontal divider line(s).
     * Pure Kotlin (no Android framework dependency) so it can be unit-tested on JVM.
     */
    fun detectCardRegions(pixels: IntArray, width: Int, height: Int): List<CardRegion> {
        if (width < 100 || height < 100) return emptyList()

        // 1. Find vertical bands of solid colored card bodies (excludes soft drop-shadows)
        val coloredRowCount = IntArray(height)
        for (y in 0 until height) {
            val rowOffset = y * width
            var count = 0
            for (x in 0 until width) {
                if (isCardBodyColor(pixels[rowOffset + x])) count++
            }
            coloredRowCount[y] = count
        }

        val minRowColored = (width * 0.45f).toInt()
        // Only bridge thin internal white divider lines (1-6px), never card-to-card white gaps (>=15px)
        val gapTolerance = (width * 0.007f).toInt().coerceIn(4, 8)

        val bands = mutableListOf<IntArray>() // [y0, y1]
        for (y in 0 until height) {
            if (coloredRowCount[y] >= minRowColored) {
                val last = bands.lastOrNull()
                if (last == null || y > last[1] + gapTolerance) {
                    bands += intArrayOf(y, y)
                } else {
                    last[1] = y
                }
            }
        }

        val results = mutableListOf<CardRegion>()
        for (band in bands) {
            val y0 = band[0]
            val y1 = band[1]
            val bandH = y1 - y0 + 1
            // Filter out thin colored navigation bars or partially peeking card edges
            if (bandH < (width * 0.24f).toInt()) continue

            // 2. Find horizontal bounds [x0, x1] of the card
            val minColColored = (bandH * 0.40f).toInt().coerceAtLeast(1)
            var x0 = -1
            var x1 = -1
            for (x in 0 until width) {
                var colCount = 0
                for (y in y0..y1) {
                    if (isCardBodyColor(pixels[y * width + x])) colCount++
                }
                if (colCount >= minColColored) {
                    if (x0 == -1) x0 = x
                    x1 = x
                }
            }
            if (x0 == -1 || x1 <= x0) continue
            val cardW = x1 - x0 + 1
            if (cardW < (width * 0.55f).toInt()) continue
            if (bandH < (cardW * 0.28f).toInt()) continue

            // 3. Detect thin light or dark horizontal divider lines sandwiched by colored background above & below
            val dividerLines = detectHorizontalDividers(pixels, width, x0, y0, cardW, bandH)
            if (dividerLines.isEmpty()) continue

            // Line 1 sits in the upper region of the card (approx 6%..35% height)
            val line1 = dividerLines.firstOrNull { line ->
                val ratio = line[0].toFloat() / bandH.toFloat()
                ratio in 0.06f..0.35f
            } ?: continue

            // Line 2 sits in the lower region, at least 24% of card height below line 1
            val line2 = dividerLines.lastOrNull { line ->
                val minBelow = line1[1] + (bandH * 0.24f).toInt()
                val maxBelow = (bandH * 0.92f).toInt()
                line[0] in minBelow..maxBelow
            }

            if (line2 == null && (bandH - line1[1]) < (bandH * 0.35f).toInt()) continue

            results += CardRegion(
                left = x0,
                top = y0,
                right = x1,
                bottom = y1,
                line1Top = line1[0],
                line1Bottom = line1[1],
                line2Top = line2?.get(0),
                line2Bottom = line2?.get(1),
            )
        }
        return results
    }

    private fun detectHorizontalDividers(
        pixels: IntArray,
        imgW: Int,
        cardLeft: Int,
        cardTop: Int,
        cardW: Int,
        cardH: Int,
    ): List<IntArray> {
        val sampleXStart = cardLeft + (cardW * 0.08f).toInt()
        val sampleXEnd = cardLeft + (cardW * 0.92f).toInt()
        val spanW = (sampleXEnd - sampleXStart).coerceAtLeast(1)

        val bgRef = estimateBackgroundWhiteness(pixels, imgW, cardLeft, cardTop, cardW, cardH)
        val whiteThreshold = max(135f, bgRef + 85f).coerceAtMost(205f)

        val minDividerCount = (spanW * 0.65f).toInt()
        val rawLines = mutableListOf<IntArray>()

        for (dy in 0 until cardH) {
            val rowOffset = (cardTop + dy) * imgW
            var dividerCount = 0
            for (x in sampleXStart until sampleXEnd) {
                val p = pixels[rowOffset + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val mn = min(r, min(g, b))
                val mx = max(r, max(g, b))
                val chroma = mx - mn
                val score = mn - 0.85f * chroma
                // Dark mode swaps the white rule for a neutral gray one. The
                // thickness and colored-band checks below exclude page gaps.
                val darkRule = mx <= 145 && chroma <= 38
                if (darkRule || (mn >= 190 && chroma <= 58) || score >= whiteThreshold) {
                    dividerCount++
                }
            }
            if (dividerCount >= minDividerCount) {
                val last = rawLines.lastOrNull()
                if (last == null || dy > last[1] + 2) {
                    rawLines += intArrayOf(dy, dy)
                } else {
                    last[1] = dy
                }
            }
        }

        // Verify each candidate is genuinely a thin divider line sandwiched by colored card interior
        val maxThickness = max(8, (cardW * 0.010f).toInt())
        val validLines = mutableListOf<IntArray>()

        for (line in rawLines) {
            val la = line[0]
            val lb = line[1]
            if ((lb - la + 1) > maxThickness) continue
            if (la < 10 || lb > cardH - 10) continue

            val aboveRatio = coloredRatioInBand(
                pixels = pixels,
                imgW = imgW,
                xStart = sampleXStart,
                xEnd = sampleXEnd,
                yStart = cardTop + max(0, la - 7),
                yEnd = cardTop + max(1, la - 2),
            )
            val belowRatio = coloredRatioInBand(
                pixels = pixels,
                imgW = imgW,
                xStart = sampleXStart,
                xEnd = sampleXEnd,
                yStart = cardTop + min(cardH - 1, lb + 3),
                yEnd = cardTop + min(cardH, lb + 8),
            )
            if (aboveRatio >= 0.55f && belowRatio >= 0.55f) {
                validLines += line
            }
        }
        return validLines
    }

    private fun coloredRatioInBand(
        pixels: IntArray,
        imgW: Int,
        xStart: Int,
        xEnd: Int,
        yStart: Int,
        yEnd: Int,
    ): Float {
        if (yEnd <= yStart || xEnd <= xStart) return 0f
        var colored = 0
        var total = 0
        for (y in yStart until yEnd) {
            val rowOff = y * imgW
            for (x in xStart until xEnd) {
                if (isCardBodyColor(pixels[rowOff + x])) colored++
                total++
            }
        }
        return if (total == 0) 0f else colored.toFloat() / total.toFloat()
    }

    /**
     * Converts white-on-colored-background text into high-contrast black-on-white grayscale,
     * optionally erasing leading row icons (book, person, clock, location pin) so OCR never
     * misreads icons as stray characters.
     */
    fun renderWhiteTextRegion(
        pixels: IntArray,
        imgW: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        eraseLeadingIcons: Boolean,
        borderPad: Int = 24,
    ): GrayscaleImage {
        val bw = right - left + 1
        val bh = bottom - top + 1

        val scores = FloatArray(bw * bh)
        val hist = IntArray(512)
        var idx = 0
        for (y in top..bottom) {
            val rowOffset = y * imgW
            for (x in left..right) {
                val p = pixels[rowOffset + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val mn = min(r, min(g, b))
                val mx = max(r, max(g, b))
                val chroma = mx - mn
                val s = mn - 0.85f * chroma
                scores[idx++] = s
                val bin = (s.toInt() + 256).coerceIn(0, 511)
                hist[bin]++
            }
        }

        val total = bw * bh
        val bgScore = percentileFromHist(hist, total, 0.55f) - 256f
        val fgScore = percentileFromHist(hist, total, 0.992f) - 256f

        val low = max(bgScore + 38f, bgScore * 0.55f + fgScore * 0.45f).coerceIn(80f, 185f)
        val high = max(low + 35f, fgScore - 16f).coerceIn(low + 35f, 245f)
        val invSpan = 1f / (high - low)

        val rawGray = ByteArray(bw * bh)
        for (i in scores.indices) {
            val norm = ((scores[i] - low) * invSpan).coerceIn(0f, 1f)
            val v = ((1f - norm) * 255f).toInt().coerceIn(0, 255)
            rawGray[i] = v.toByte()
        }

        var erasedCount = 0
        if (eraseLeadingIcons) {
            erasedCount = eraseRowLeadingIcons(rawGray, bw, bh)
        }

        val outW = bw + borderPad * 2
        val outH = bh + borderPad * 2
        val padded = ByteArray(outW * outH) { 0xFF.toByte() }
        for (y in 0 until bh) {
            System.arraycopy(rawGray, y * bw, padded, (y + borderPad) * outW + borderPad, bw)
        }

        return GrayscaleImage(
            width = outW,
            height = outH,
            grays = padded,
            erasedIconCount = erasedCount,
        )
    }

    private fun eraseRowLeadingIcons(gray: ByteArray, bw: Int, bh: Int): Int {
        val minInkPerRow = max(5, (bw * 0.005f).toInt())
        val rows = mutableListOf<IntArray>()
        for (y in 0 until bh) {
            val offset = y * bw
            var inkCount = 0
            for (x in 0 until bw) {
                if ((gray[offset + x].toInt() and 0xFF) < 180) inkCount++
            }
            if (inkCount >= minInkPerRow) {
                val last = rows.lastOrNull()
                if (last == null || y > last[1] + 4) {
                    rows += intArrayOf(y, y)
                } else {
                    last[1] = y
                }
            }
        }

        val validRows = rows.filter { (it[1] - it[0] + 1) >= 12 }
        if (validRows.isEmpty()) return 0

        val medianH = validRows.map { it[1] - it[0] + 1 }.sorted()[validRows.size / 2].toFloat()
        var erased = 0

        for (rIdx in validRows.indices) {
            val ry0 = validRows[rIdx][0]
            val ry1 = validRows[rIdx][1]
            val rh = ry1 - ry0 + 1

            val isGroupStart = if (rIdx <= 1) {
                true
            } else {
                val prevBottom = validRows[rIdx - 1][1]
                val verticalGap = ry0 - prevBottom
                verticalGap >= medianH * 0.70f
            }
            if (!isGroupStart) continue

            val segs = mutableListOf<IntArray>()
            for (x in 0 until bw) {
                var hasInk = false
                for (y in ry0..ry1) {
                    if ((gray[y * bw + x].toInt() and 0xFF) < 180) {
                        hasInk = true
                        break
                    }
                }
                if (hasInk) {
                    val last = segs.lastOrNull()
                    if (last == null || x > last[1] + 2) {
                        segs += intArrayOf(x, x)
                    } else {
                        last[1] = x
                    }
                }
            }

            if (segs.size < 2) continue
            val first = segs[0]
            val second = segs[1]
            val firstW = first[1] - first[0] + 1
            val gap = second[0] - first[1] - 1

            val nearLeftEdge = first[0] <= (bw * 0.14f).toInt()
            val iconWidthOk = firstW >= rh * 0.42f && firstW <= rh * 1.55f
            val wideGapAfterIcon = gap >= rh * 0.24f

            if (nearLeftEdge && iconWidthOk && wideGapAfterIcon) {
                val ey0 = max(0, ry0 - 3)
                val ey1 = min(bh - 1, ry1 + 3)
                val ex0 = max(0, first[0] - 3)
                val ex1 = min(bw - 1, first[1] + 3)
                for (y in ey0..ey1) {
                    val off = y * bw
                    for (x in ex0..ex1) {
                        gray[off + x] = 0xFF.toByte()
                    }
                }
                erased++
            }
        }
        return erased
    }

    private fun estimateBackgroundWhiteness(
        pixels: IntArray,
        imgW: Int,
        cardLeft: Int,
        cardTop: Int,
        cardW: Int,
        cardH: Int,
    ): Float {
        val hist = IntArray(512)
        var total = 0
        val stepY = max(1, cardH / 40)
        val stepX = max(1, cardW / 40)
        var y = cardTop
        while (y < cardTop + cardH) {
            val rowOff = y * imgW
            var x = cardLeft
            while (x < cardLeft + cardW) {
                val p = pixels[rowOff + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val mn = min(r, min(g, b))
                val mx = max(r, max(g, b))
                val s = mn - 0.85f * (mx - mn)
                hist[(s.toInt() + 256).coerceIn(0, 511)]++
                total++
                x += stepX
            }
            y += stepY
        }
        return if (total == 0) 0f else percentileFromHist(hist, total, 0.50f) - 256f
    }

    private fun percentileFromHist(hist: IntArray, total: Int, p: Float): Int {
        val target = (total * p).toInt().coerceIn(0, total)
        var acc = 0
        for (i in hist.indices) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return hist.lastIndex
    }

    /**
     * Matches saturated colored card backgrounds while rejecting white margins, dark text,
     * and pale tinted drop-shadows around cards (which have mn > 195 or chroma < 45).
     */
    private fun isCardBodyColor(argb: Int): Boolean {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        return (mx - mn) >= 45 && mn <= 195 && mx >= 65
    }

    private fun grayscaleToBitmap(img: GrayscaleImage, minTargetWidth: Int = 0): Bitmap {
        val argb = IntArray(img.width * img.height)
        for (i in img.grays.indices) {
            val g = img.grays[i].toInt() and 0xFF
            argb[i] = Color.rgb(g, g, g)
        }
        val bmp = Bitmap.createBitmap(img.width, img.height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(argb, 0, img.width, 0, 0, img.width, img.height)

        // Gently upscale small crops so ML Kit sees large, crisp Chinese strokes
        if (minTargetWidth > 0 && bmp.width in 1 until minTargetWidth) {
            val scale = (minTargetWidth.toFloat() / bmp.width.toFloat()).coerceAtMost(2.0f)
            val tw = (bmp.width * scale).toInt().coerceAtLeast(bmp.width)
            val th = (bmp.height * scale).toInt().coerceAtLeast(bmp.height)
            val upscaled = Bitmap.createScaledBitmap(bmp, tw, th, true)
            if (upscaled !== bmp) {
                bmp.recycle()
                return upscaled
            }
        }
        return bmp
    }
}

package com.local.simpletimetable.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.util.zip.GZIPInputStream

class CardImageProcessorTest {

    @Test fun twoDarkModeCardsWithGrayRules() {
        val w = 720
        val h = 1160
        val pixels = IntArray(w * h) { 0xFF121212.toInt() }
        for ((i, top) in listOf(64, 578).withIndex()) {
            val color = if (i == 0) 0xFF005487.toInt() else 0xFFAC76FF.toInt()
            fillRect(pixels, w, 25, top, 695, top + 500, color)
            for (dy in listOf(78, 384)) {
                fillRect(pixels, w, 50, top + dy, 670, top + dy + 1, 0xFF464646.toInt())
            }
        }
        val cards = CardImageProcessor.detectCardRegions(pixels, w, h)
        assertEquals(2, cards.size)
        assertTrue(cards.all { it.line1Top == 78 && it.line2Top == 384 })
    }

    // Optional local fixture. Keep personal screenshots out of the source tree and APK.
    @Test fun inspectDarkModeSelectionScreenshot() {
        val path = System.getenv("TIMETABLE_SAMPLE")
        org.junit.Assume.assumeTrue(!path.isNullOrBlank())
        // Android's compilation stubs do not expose desktop ImageIO. The JVM test runner does.
        val image = Class.forName("javax.imageio.ImageIO").getMethod("read", java.io.File::class.java)
            .invoke(null, java.io.File(requireNotNull(path)))
        val w = image.javaClass.getMethod("getWidth").invoke(image) as Int
        val h = image.javaClass.getMethod("getHeight").invoke(image) as Int
        val pixels = image.javaClass.methods.single { it.name == "getRGB" && it.parameterCount == 7 }
            .invoke(image, 0, 0, w, h, null, 0, w) as IntArray
        val cards = CardImageProcessor.detectCardRegions(pixels, w, h)
        assertEquals("Card regions: $cards", 2, cards.size)
        for ((i, card) in cards.withIndex()) {
            val offset = i * 1026
            assertTrue("$card", card.top + card.line1Bottom in (768 + offset)..(781 + offset))
            val end = requireNotNull(card.line2Top)
            assertTrue("$card", card.top + end in (1379 + offset)..(1392 + offset))
            val gray = CardImageProcessor.renderWhiteTextRegion(
                pixels, w, card.left + 18, card.top + card.line1Bottom + 10,
                card.right - 18, card.top + end - 10, true,
            )
            assertEquals("Leading icons in card $i", 4, gray.erasedIconCount)
        }
    }

    @Test
    fun `detects real uploaded course card, divider lines, and erases all 4 leading icons`() {
        val stream = javaClass.classLoader!!.getResourceAsStream("sample_card.argb.gz")
        org.junit.Assume.assumeNotNull(stream)
        val (w, h, pixels) = DataInputStream(BufferedInputStream(GZIPInputStream(stream))).use { dis ->
            val width = dis.readInt()
            val height = dis.readInt()
            val arr = IntArray(width * height)
            for (i in arr.indices) {
                arr[i] = dis.readInt()
            }
            Triple(width, height, arr)
        }

        val regions = CardImageProcessor.detectCardRegions(pixels, w, h)
        assertEquals("Should detect exactly 1 course card box", 1, regions.size)

        val card = regions.first()
        assertTrue("Card width should cover >80% of sample", card.width > w * 0.80)
        assertTrue("Line 1 should sit around 10%-20% height", card.line1Top in (card.height * 0.10).toInt()..(card.height * 0.20).toInt())
        assertNotNull("Line 2 should be detected", card.line2Top)
        assertTrue("Line 2 should sit around 70%-85% height", card.line2Top!! in (card.height * 0.70).toInt()..(card.height * 0.85).toInt())

        val padX = (card.width * 0.014f).toInt().coerceAtLeast(4)
        val padY = (card.height * 0.008f).toInt().coerceAtLeast(3)
        val bodyGray = CardImageProcessor.renderWhiteTextRegion(
            pixels = pixels,
            imgW = w,
            left = card.left + padX,
            top = card.top + card.line1Bottom + padY,
            right = card.right - padX,
            bottom = card.top + card.line2Top!! - padY,
            eraseLeadingIcons = true,
            borderPad = 24,
        )
        assertEquals("Should erase book, person, clock, and location pin icons", 4, bodyGray.erasedIconCount)
    }

    @Test
    fun `detects multiple stacked cards on full phone screenshot while ignoring blue navbar and white margins`() {
        val w = 1080
        val h = 2100
        val pixels = IntArray(w * h) { 0xFFF5F6FA.toInt() } // light gray page background

        // Top blue app bar (no white divider lines -> MUST be ignored)
        fillRect(pixels, w, 0, 60, w - 1, 180, 0xFF3A7BD5.toInt())

        // Card 1: blue-purple card at y=220..920 with 2 white divider lines
        drawSyntheticCard(
            pixels = pixels,
            imgW = w,
            left = 40,
            top = 220,
            right = 1040,
            bottom = 920,
            bgColor = 0xFF4F7CE8.toInt(),
            line1Offset = 105,
            line2Offset = 560,
        )

        // Card 2: teal-green card at y=960..1660 with 2 white divider lines
        drawSyntheticCard(
            pixels = pixels,
            imgW = w,
            left = 40,
            top = 960,
            right = 1040,
            bottom = 1660,
            bgColor = 0xFF2FA38A.toInt(),
            line1Offset = 100,
            line2Offset = 550,
        )

        val regions = CardImageProcessor.detectCardRegions(pixels, w, h)
        assertEquals("Should detect exactly 2 course cards and ignore top blue navbar", 2, regions.size)

        assertEquals(220, regions[0].top)
        assertEquals(920, regions[0].bottom)
        assertTrue(regions[0].line1Top in 103..107)
        assertTrue(regions[0].line2Top!! in 558..562)

        assertEquals(960, regions[1].top)
        assertEquals(1660, regions[1].bottom)
        assertTrue(regions[1].line1Top in 98..102)
        assertTrue(regions[1].line2Top!! in 548..552)
    }

    @Test
    fun `handles bottom-cropped card with only first divider line`() {
        val w = 1080
        val h = 700
        val pixels = IntArray(w * h) { 0xFFFFFFFF.toInt() }

        drawSyntheticCard(
            pixels = pixels,
            imgW = w,
            left = 40,
            top = 40,
            right = 1040,
            bottom = 690,
            bgColor = 0xFF5375DF.toInt(),
            line1Offset = 110,
            line2Offset = null,
        )

        val regions = CardImageProcessor.detectCardRegions(pixels, w, h)
        assertEquals(1, regions.size)
        assertTrue(regions[0].line1Top in 108..112)
        assertNull(regions[0].line2Top)
    }

    @Test
    fun `returns empty list for plain white screenshot without colored cards`() {
        val w = 1080
        val h = 1920
        val pixels = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        // Draw dark gray text-like horizontal stripes (low chroma)
        fillRect(pixels, w, 60, 200, 900, 240, 0xFF333333.toInt())
        fillRect(pixels, w, 60, 300, 900, 340, 0xFF555555.toInt())

        val regions = CardImageProcessor.detectCardRegions(pixels, w, h)
        assertTrue(regions.isEmpty())
    }

    @Test
    fun `detects 2 distinct cards on real phone screenshot 1 without merging top blue navbar`() {
        val (w, h, pixels) = loadGzipArgb("screen1.argb.gz")
        val regions = CardImageProcessor.detectCardRegions(pixels, w, h)
        assertEquals("Screenshot 1 must yield exactly 2 cards", 2, regions.size)
        regions.forEach { card ->
            assertNotNull("Each card must have divider line 2", card.line2Top)
            val padX = (card.width * 0.014f).toInt().coerceAtLeast(4)
            val padY = (card.height * 0.010f).toInt().coerceAtLeast(4)
            val body = CardImageProcessor.renderWhiteTextRegion(
                pixels = pixels,
                imgW = w,
                left = card.left + padX,
                top = card.top + card.line1Bottom + padY,
                right = card.right - padX,
                bottom = card.top + card.line2Top!! - padY,
                eraseLeadingIcons = true,
            )
            assertEquals("Each card should erase all 4 row icons", 4, body.erasedIconCount)
        }
    }

    @Test
    fun `detects 2 distinct cards on real phone screenshot 3 without card drop-shadow merging`() {
        val (w, h, pixels) = loadGzipArgb("screen3.argb.gz")
        val regions = CardImageProcessor.detectCardRegions(pixels, w, h)
        assertEquals("Screenshot 3 must yield exactly 2 distinct cards", 2, regions.size)
        regions.forEach { card ->
            assertNotNull(card.line2Top)
            val padX = (card.width * 0.014f).toInt().coerceAtLeast(4)
            val padY = (card.height * 0.010f).toInt().coerceAtLeast(4)
            val body = CardImageProcessor.renderWhiteTextRegion(
                pixels = pixels,
                imgW = w,
                left = card.left + padX,
                top = card.top + card.line1Bottom + padY,
                right = card.right - padX,
                bottom = card.top + card.line2Top!! - padY,
                eraseLeadingIcons = true,
            )
            assertEquals(4, body.erasedIconCount)
        }
    }

    @Test
    fun `erases leading icons on synthetic colored card body while preserving continuation rows`() {
        val w = 900
        val h = 640
        val pixels = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        drawSyntheticCard(
            pixels = pixels,
            imgW = w,
            left = 30,
            top = 20,
            right = 870,
            bottom = 620,
            bgColor = 0xFF4A78D6.toInt(),
            line1Offset = 95,
            line2Offset = 485,
        )
        // Draw 4 synthetic leading-icon rows (course, teacher, time1, loc1) + 2 continuation rows
        val cardLeft = 30
        val bodyTop = 20 + 98 + 10
        val iconRows = listOf(35, 115, 195, 325)
        for (ry in iconRows) {
            // Leading icon (30x30) + wide gap (14px) + text strokes
            fillRect(pixels, w, cardLeft + 32, bodyTop + ry, cardLeft + 62, bodyTop + ry + 30, 0xFFFFFFFF.toInt())
            for (c in 0 until 6) {
                val tx = cardLeft + 76 + c * 36
                fillRect(pixels, w, tx, bodyTop + ry, tx + 28, bodyTop + ry + 30, 0xFFFFFFFF.toInt())
            }
        }
        // Continuation rows (tight vertical gap 18px, no icon gap)
        for (ry in listOf(243, 373)) {
            for (c in 0 until 6) {
                val tx = cardLeft + 34 + c * 34
                fillRect(pixels, w, tx, bodyTop + ry, tx + 28, bodyTop + ry + 28, 0xFFFFFFFF.toInt())
            }
        }

        val regions = CardImageProcessor.detectCardRegions(pixels, w, h)
        assertEquals(1, regions.size)
        val card = regions.single()
        assertNotNull(card.line2Top)
        val padX = (card.width * 0.014f).toInt().coerceAtLeast(4)
        val padY = (card.height * 0.010f).toInt().coerceAtLeast(4)
        val body = CardImageProcessor.renderWhiteTextRegion(
            pixels = pixels,
            imgW = w,
            left = card.left + padX,
            top = card.top + card.line1Bottom + padY,
            right = card.right - padX,
            bottom = card.top + card.line2Top!! - padY,
            eraseLeadingIcons = true,
        )
        assertEquals(4, body.erasedIconCount)
    }

    private fun loadGzipArgb(resourceName: String): Triple<Int, Int, IntArray> {
        val stream = javaClass.classLoader!!.getResourceAsStream(resourceName)
        org.junit.Assume.assumeNotNull(stream)
        return DataInputStream(BufferedInputStream(GZIPInputStream(stream))).use { dis ->
            val width = dis.readInt()
            val height = dis.readInt()
            val arr = IntArray(width * height)
            for (i in arr.indices) {
                arr[i] = dis.readInt()
            }
            Triple(width, height, arr)
        }
    }

    private fun drawSyntheticCard(
        pixels: IntArray,
        imgW: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        bgColor: Int,
        line1Offset: Int,
        line2Offset: Int?,
    ) {
        fillRect(pixels, imgW, left, top, right, bottom, bgColor)
        val lineLeft = left + 36
        val lineRight = right - 36
        fillRect(pixels, imgW, lineLeft, top + line1Offset, lineRight, top + line1Offset + 3, 0xFFFFFFFF.toInt())
        if (line2Offset != null) {
            fillRect(pixels, imgW, lineLeft, top + line2Offset, lineRight, top + line2Offset + 3, 0xFFFFFFFF.toInt())
        }
    }

    private fun fillRect(pixels: IntArray, imgW: Int, x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
        for (y in y0..y1) {
            val row = y * imgW
            for (x in x0..x1) {
                pixels[row + x] = color
            }
        }
    }
}

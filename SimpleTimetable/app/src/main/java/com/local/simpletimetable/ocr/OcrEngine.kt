package com.local.simpletimetable.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class RecognizedCardData(
    val bodyLines: List<String>,
    val headerLines: List<String>,
    val footerLines: List<String>,
)

data class CardOcrBatchResult(
    val cards: List<RecognizedCardData>,
)

class OcrEngine(private val context: Context) {

    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    /**
     * Detects colored course card boxes with horizontal divider lines in [uri],
     * ignores everything outside those boxes, enhances each card's middle body region
     * (below line 1, above line 2) into crisp black-on-white without leading icons,
     * and runs offline Chinese OCR per card.
     */
    suspend fun recognizeCardsFromUri(uri: Uri): CardOcrBatchResult = withContext(Dispatchers.IO) {
        val source = decodePreservingWidth(uri, targetMaxWidth = 1440, maxTotalPixels = 20_000_000)
            ?: throw IllegalArgumentException("无法读取所选图片")

        val extractedCards = try {
            CardImageProcessor.extractCardsFromBitmap(source)
        } finally {
            source.recycle()
        }

        if (extractedCards.isEmpty()) {
            return@withContext CardOcrBatchResult(cards = emptyList())
        }

        val recognized = mutableListOf<RecognizedCardData>()
        for (card in extractedCards) {
            try {
                val bodyLines = recognizeBitmapLines(card.bodyBitmap)
                val headerLines = card.headerBitmap?.let { recognizeBitmapLines(it) } ?: emptyList()
                val footerLines = card.footerBitmap?.let { recognizeBitmapLines(it) } ?: emptyList()
                if (bodyLines.isNotEmpty()) {
                    recognized += RecognizedCardData(
                        bodyLines = bodyLines,
                        headerLines = headerLines,
                        footerLines = footerLines,
                    )
                }
            } finally {
                card.bodyBitmap.recycle()
                card.headerBitmap?.recycle()
                card.footerBitmap?.recycle()
            }
        }
        CardOcrBatchResult(cards = recognized)
    }

    private suspend fun recognizeBitmapLines(bitmap: Bitmap): List<String> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val visionText: Text = recognizer.process(image).awaitResult()
        val items = mutableListOf<OcrLineItem>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox
                if (box != null) {
                    items += OcrLineItem(
                        text = line.text,
                        left = box.left,
                        top = box.top,
                        right = box.right,
                        bottom = box.bottom,
                    )
                } else if (line.text.isNotBlank()) {
                    items += OcrLineItem(line.text, 0, items.size * 30, 100, (items.size + 1) * 30)
                }
            }
        }
        return CourseTextParser.sortAndMergeOcrLines(items)
    }

    /**
     * Decodes [uri] while keeping horizontal width crisp (important for tall scrolling screenshots
     * containing multiple course cards), bounded by [maxTotalPixels] to prevent OOM.
     */
    private fun decodePreservingWidth(
        uri: Uri,
        targetMaxWidth: Int,
        maxTotalPixels: Int,
    ): Bitmap? {
        val resolver = context.contentResolver

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return null

        val rotationDegrees = readExifRotation(uri)
        val effectiveW = if (rotationDegrees == 90 || rotationDegrees == 270) origH else origW

        var inSampleSize = 1
        while ((effectiveW / (inSampleSize * 2)) >= targetMaxWidth ||
            ((origW.toLong() * origH.toLong()) / (inSampleSize.toLong() * inSampleSize.toLong())) > maxTotalPixels
        ) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        if (rotationDegrees != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) {
                bitmap.recycle()
                bitmap = rotated
            }
        }

        if (bitmap.width > targetMaxWidth) {
            val ratio = targetMaxWidth.toFloat() / bitmap.width.toFloat()
            val targetW = targetMaxWidth
            val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            if (scaled !== bitmap) {
                bitmap.recycle()
                bitmap = scaled
            }
        }
        return bitmap
    }

    private fun readExifRotation(uri: Uri): Int {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { e ->
            if (cont.isActive) cont.resumeWithException(e)
        }
        addOnCanceledListener {
            cont.cancel()
        }
    }
}

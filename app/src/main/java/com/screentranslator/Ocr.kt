package com.screentranslator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

data class Block(val text: String, val box: Rect)

/** لازم تتنادى من thread في الخلفية */
fun readScreen(context: Context, bitmap: Bitmap, language: String): List<Block> {
    if (language == "ar") return readArabic(context, bitmap)
    val options = when (language) {
        "zh" -> ChineseTextRecognizerOptions.Builder().build()
        "ja" -> JapaneseTextRecognizerOptions.Builder().build()
        "ko" -> KoreanTextRecognizerOptions.Builder().build()
        "hi" -> DevanagariTextRecognizerOptions.Builder().build()
        else -> TextRecognizerOptions.DEFAULT_OPTIONS
    }
    val recognizer = TextRecognition.getClient(options)
    try {
        val result = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
        return result.textBlocks.mapNotNull { b -> b.boundingBox?.let { Block(b.text.replace('\n', ' '), it) } }
    } finally {
        recognizer.close()
    }
}

/** ML Kit مابيقراش العربي، فبنستخدم Tesseract */
private fun readArabic(context: Context, bitmap: Bitmap): List<Block> {
    val dir = File(context.filesDir, "tessdata").apply { mkdirs() }
    val data = File(dir, "ara.traineddata")
    if (!data.exists()) {
        context.assets.open("tessdata/ara.traineddata").use { input -> data.outputStream().use { input.copyTo(it) } }
    }
    val tess = TessBaseAPI()
    check(tess.init(context.filesDir.absolutePath, "ara")) { "Tesseract init failed" }
    val blocks = mutableListOf<Block>()
    try {
        tess.setImage(bitmap)
        tess.utF8Text
        val iterator = tess.resultIterator ?: return blocks
        val level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
        iterator.begin()
        do {
            val text = iterator.getUTF8Text(level)?.trim()
            if (!text.isNullOrEmpty() && iterator.confidence(level) > 40) blocks.add(Block(text, iterator.getBoundingRect(level)))
        } while (iterator.next(level))
        iterator.delete()
    } finally {
        tess.recycle()
    }
    return blocks
}

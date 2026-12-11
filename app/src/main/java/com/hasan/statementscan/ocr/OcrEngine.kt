package com.hasan.statementscan.ocr

import android.graphics.Bitmap
import com.hasan.statementscan.model.Statement

class OcrException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind {
        NO_INTERNET, API_KEY_MISSING, INVALID_API_KEY, RATE_LIMIT, SERVER,
        BAD_IMAGE, INVALID_JSON, MODEL_MISSING, OTHER
    }

    /** Errors that make continuing with the next page pointless. */
    val isFatal: Boolean
        get() = kind in setOf(Kind.NO_INTERNET, Kind.API_KEY_MISSING, Kind.INVALID_API_KEY, Kind.MODEL_MISSING, Kind.RATE_LIMIT)
}

interface OcrEngine {
    val id: String

    /** Recognises one page. [onProgress] gets (0..1, message). */
    suspend fun recognize(page: Bitmap, pageIndex: Int, onProgress: (Float, String) -> Unit): Statement
}

package com.victorious.cam.effects

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Person confidence (0..1) per cell of a [width]x[height] grid covering the whole frame. */
class SegmentationMask(val width: Int, val height: Int, val confidence: FloatArray) {
    init {
        require(confidence.size == width * height) { "mask size mismatch" }
    }
}

/** Finds the person in a frame. Implementations run fully on the device. */
interface PersonSegmenter : Closeable {
    fun segment(frame: Bitmap): SegmentationMask
}

/**
 * MediaPipe Selfie Segmentation (256x256, Apache 2.0) run with LiteRT (TensorFlow Lite,
 * Apache 2.0). The model is bundled in assets; nothing is downloaded and no frame leaves the
 * phone. The model's transpose-convolution layer is a MediaPipe custom op that LiteRT's
 * XNNPACK delegate handles, so XNNPACK must stay on.
 */
class LiteRtSelfieSegmenter private constructor(
    private val interpreter: Interpreter
) : PersonSegmenter {
    private val pixels = IntArray(SIZE * SIZE)
    private val inputFloats = FloatArray(SIZE * SIZE * 3)
    private val input = ByteBuffer.allocateDirect(SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder())
    private val output = ByteBuffer.allocateDirect(SIZE * SIZE * 4).order(ByteOrder.nativeOrder())

    @Synchronized
    override fun segment(frame: Bitmap): SegmentationMask {
        val scaled = Bitmap.createScaledBitmap(frame, SIZE, SIZE, true)
        scaled.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        if (scaled !== frame) scaled.recycle()
        SegmenterInput.fill(pixels, inputFloats)
        input.rewind()
        input.asFloatBuffer().put(inputFloats)
        output.rewind()
        interpreter.run(input, output)
        output.rewind()
        val conf = FloatArray(SIZE * SIZE)
        output.asFloatBuffer().get(conf)
        return SegmentationMask(SIZE, SIZE, conf)
    }

    @Synchronized
    override fun close() = interpreter.close()

    companion object {
        const val SIZE = 256
        const val MODEL_ASSET = "models/selfie_segmenter.tflite"

        fun create(context: Context): LiteRtSelfieSegmenter {
            val bytes = context.assets.open(MODEL_ASSET).use { it.readBytes() }
            val model = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            model.put(bytes)
            model.rewind()
            val options = Interpreter.Options()
                .setNumThreads(2)
                .setUseXNNPACK(true)
            return LiteRtSelfieSegmenter(Interpreter(model, options))
        }
    }
}

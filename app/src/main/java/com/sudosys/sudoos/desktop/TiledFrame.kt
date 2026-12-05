package com.sudosys.sudoos.desktop

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint

/**
 * The desktop picture, split into [TILE]-pixel square bitmaps.
 *
 * Android copies a changed bitmap to the GPU in full on the next frame. With one big bitmap a
 * blinking cursor re-uploaded the whole desktop (several MB) every frame; with tiles only the
 * parts that changed are uploaded.
 */
class TiledFrame(val width: Int, val height: Int) {
    private val cols = (width + TILE - 1) / TILE
    private val rows = (height + TILE - 1) / TILE
    private val tiles = Array(cols * rows) { i ->
        val tx = i % cols
        val ty = i / cols
        Bitmap.createBitmap(
            minOf(TILE, width - tx * TILE),
            minOf(TILE, height - ty * TILE),
            Bitmap.Config.ARGB_8888,
        ).apply { setHasAlpha(false) }
    }
    private val tileMatrix = Matrix()

    /** Copies the rectangle (x, y, w, h) of [pixels] (a full ARGB frame [width] wide) into the tiles. */
    fun update(pixels: IntArray, x: Int, y: Int, w: Int, h: Int) {
        val x2 = x + w
        val y2 = y + h
        for (ty in y / TILE..(y2 - 1) / TILE) {
            val top = ty * TILE
            val y0 = maxOf(y, top)
            val y1 = minOf(y2, top + TILE)
            for (tx in x / TILE..(x2 - 1) / TILE) {
                val left = tx * TILE
                val x0 = maxOf(x, left)
                val x1 = minOf(x2, left + TILE)
                tiles[ty * cols + tx].setPixels(pixels, y0 * width + x0, width, x0 - left, y0 - top, x1 - x0, y1 - y0)
            }
        }
    }

    /** Draws the whole picture with [matrix] (picture to view coordinates). */
    fun draw(canvas: Canvas, matrix: Matrix, paint: Paint) {
        for (i in tiles.indices) {
            tileMatrix.setTranslate(((i % cols) * TILE).toFloat(), ((i / cols) * TILE).toFloat())
            tileMatrix.postConcat(matrix)
            canvas.drawBitmap(tiles[i], tileMatrix, paint)
        }
    }

    companion object {
        const val TILE = 256
    }
}

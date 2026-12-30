package org.netpractice.app

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.hypot
import kotlin.random.Random

/** Shared pitch and shot marks for the live chart and exported highlight frame. */
internal class WagonWheelDrawing {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var flightStrokeWidth = 0f
    private var flightDashes: DashPathEffect? = null
    private val shaderMatrix = Matrix()
    private val grassShade = RadialGradient(0f, 0f, 1f,
        intArrayOf(0xff426331.toInt(), 0xff345329.toInt(), 0xff203a22.toInt()),
        floatArrayOf(0f, .7f, 1f), Shader.TileMode.CLAMP)
    private val grain = BitmapShader(grassGrain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

    fun ground(canvas: Canvas, cx: Float, cy: Float, r: Float, geometry: WheelGeometry, scale: Float,
               boundary: Int, showSectors: Boolean = false) {
        val rope = (r * geometry.rope).toFloat()
        val inset = (r * geometry.strikerInset).toFloat()
        val strikerY = cy - inset
        paint.style = Paint.Style.FILL
        paint.color = 0xff15291d.toInt()
        canvas.drawCircle(cx, cy + 2f * scale, rope + 4f * scale, paint)
        if (rope < r) {
            paint.color = 0xff182c25.toInt()
            canvas.drawCircle(cx, cy, r, paint)
        }
        paint.color = 0xff233a20.toInt()
        canvas.drawCircle(cx, cy, rope + 2.3f * scale, paint)

        path.reset()
        path.addCircle(cx, cy, rope, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(path)
        paint.color = Color.WHITE
        shaderMatrix.setScale(rope, rope)
        shaderMatrix.postTranslate(cx, cy)
        grassShade.setLocalMatrix(shaderMatrix)
        paint.shader = grassShade
        canvas.drawCircle(cx, cy, rope, paint)
        paint.shader = null

        // Alternating mowing direction catches the light differently on each pass.
        val bandWidth = rope / 6f
        paint.color = 0x205b7731
        for (band in -6..5 step 2) {
            val left = cx + band * bandWidth
            canvas.drawRect(left, cy - rope, left + bandWidth, cy + rope, paint)
        }
        paint.color = 0x14091107
        for (band in -5..5 step 2) {
            val left = cx + band * bandWidth
            canvas.drawRect(left, cy - rope, left + bandWidth, cy + rope, paint)
        }
        paint.color = Color.WHITE
        shaderMatrix.setScale(.8f * scale, .8f * scale)
        grain.setLocalMatrix(shaderMatrix)
        paint.shader = grain
        canvas.drawCircle(cx, cy, rope, paint)
        paint.shader = null
        canvas.restore()

        paint.style = Paint.Style.STROKE
        if (showSectors) {
            paint.color = 0x399ea281
            paint.strokeWidth = .65f * scale
            for (sector in cricketRegions.indices) {
                val (dx, dy) = geometry.offset(22.5 + 45.0 * sector, geometry.boundary.toDouble(), null)
                canvas.drawLine(cx, strikerY, cx + dx.toFloat() * r, strikerY + dy.toFloat() * r, paint)
            }
        }
        if (boundary > 30) {
            val inner = rope * 27.432f / boundary // 30 yards
            paint.color = 0x557e9a6a
            paint.strokeWidth = .7f * scale
            canvas.drawCircle(cx, cy, inner, paint)
            paint.color = 0xa5c7d4a7.toInt()
            paint.strokeWidth = .85f * scale
            paint.style = Paint.Style.FILL
            for (mark in 0 until 48) {
                val (dx, dy) = wheelOffset(7.5 * mark, null)
                canvas.drawCircle(cx + dx.toFloat() * inner, cy + dy.toFloat() * inner, .62f * scale, paint)
            }
            paint.style = Paint.Style.STROKE
        }
        paint.color = 0xffa8b991.toInt()
        paint.strokeWidth = 1.15f * scale
        canvas.drawCircle(cx, cy, rope, paint)
        paint.style = Paint.Style.FILL

        val halfWidth = rope * .051f
        val top = cy - rope * .18f
        val bottom = cy + rope * .18f
        paint.color = 0x80252b16.toInt()
        canvas.drawRect(cx - halfWidth - scale, top - scale, cx + halfWidth + scale, bottom + scale, paint)
        paint.color = 0xffad9363.toInt()
        canvas.drawRect(cx - halfWidth, top, cx + halfWidth, bottom, paint)
        paint.color = 0xffccb17f.toInt()
        canvas.drawRect(cx - halfWidth * .68f, top, cx + halfWidth * .3f, bottom, paint)
        for (end in listOf(-1f, 1f)) {
            val crease = cy + end * inset
            val wicket = cy + end * rope * .158f
            val side = halfWidth * .76f
            paint.color = 0xfffff2cc.toInt()
            paint.strokeWidth = minOf(.9f * scale, .009f * rope)
            canvas.drawLine(cx - halfWidth, crease, cx + halfWidth, crease, paint)
            canvas.drawLine(cx - side, wicket, cx + side, wicket, paint)
            for (x in listOf(cx - side, cx + side)) {
                canvas.drawLine(x, crease, x, wicket + end * rope * .014f, paint)
            }
            paint.color = 0xff4c321d.toInt()
            for (i in -1..1) {
                canvas.drawCircle(cx + i * rope * .014f, wicket, rope * .0058f, paint)
            }
        }
    }

    fun ray(canvas: Canvas, cx: Float, cy: Float, radius: Float, trace: WheelTrace, color: Int,
            width: Float, landed: Boolean = true) {
        val x = cx + (trace.end.x * radius).toFloat()
        val y = cy + (trace.end.y * radius).toFloat()
        if (x == cx && y == cy) return
        if (trace.lofted) {
            loftedRay(canvas, cx, cy, x, y, color, width, landed)
            return
        }

        path.reset()
        path.moveTo(cx, cy)
        path.lineTo(x, y)

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = width * 2.8f
        paint.color = color
        paint.alpha = 48
        canvas.drawPath(path, paint)
        paint.strokeWidth = width
        paint.alpha = 227
        canvas.drawPath(path, paint)

        paint.style = Paint.Style.FILL
        paint.alpha = 54
        canvas.drawCircle(x, y, width * 2.5f, paint)
        paint.alpha = 255
        canvas.drawCircle(x, y, width * 1.43f, paint)
        paint.color = 0xcffff9e8.toInt()
        canvas.drawCircle(x - width * .35f, y - width * .35f, width * .52f, paint)
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun loftedRay(canvas: Canvas, cx: Float, cy: Float, x: Float, y: Float,
                          color: Int, width: Float, landed: Boolean) {
        val landingRadius = width * 2.15f
        val length = hypot(x - cx, y - cy)
        val visible = (1f - (if (landed) width * 3.25f / length else 0f)).coerceAtLeast(0f)
        if (visible > 0f) {
            if (flightStrokeWidth != width) {
                flightStrokeWidth = width
                flightDashes = DashPathEffect(floatArrayOf(width * 4.5f, width * 3.8f), 0f)
            }
            path.reset()
            path.moveTo(cx, cy)
            path.lineTo(cx + (x - cx) * visible, cy + (y - cy) * visible)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = width
            paint.color = color
            paint.pathEffect = flightDashes
            canvas.drawPath(path, paint)
            paint.pathEffect = null
            paint.strokeCap = Paint.Cap.BUTT
        }

        if (landed) {
            paint.style = Paint.Style.FILL
            paint.color = 0xff253d22.toInt()
            canvas.drawCircle(x, y, landingRadius, paint)
            paint.style = Paint.Style.STROKE
            paint.color = 0xb51a2d20.toInt()
            paint.strokeWidth = width * 2.3f
            canvas.drawCircle(x, y, landingRadius, paint)
            paint.color = color
            paint.strokeWidth = width * 1.15f
            canvas.drawCircle(x, y, landingRadius, paint)
        } else {
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas.drawCircle(x, y, width, paint)
        }
    }

    private companion object {
        val grassGrain: Bitmap by lazy {
            val size = 128
            val random = Random(38)
            val pixels = IntArray(size * size) {
                val alpha = random.nextInt(22)
                (alpha shl 24) or (if (random.nextBoolean()) 0xe5e7a6 else 0x061104)
            }
            Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        }
    }
}

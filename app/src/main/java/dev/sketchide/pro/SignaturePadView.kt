
package dev.sketchide.pro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

class SignaturePadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val signaturePath = Path()

    private val signaturePaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        isAntiAlias = true
    }

    var hasSignature = false
        private set

    var onSignatureChanged: (() -> Unit)? = null

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(signaturePath, signaturePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {

            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)

                signaturePath.moveTo(event.x, event.y)
                hasSignature = true
                onSignatureChanged?.invoke()

                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                signaturePath.lineTo(event.x, event.y)
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP -> {
                signaturePath.lineTo(event.x, event.y)
                parent?.requestDisallowInterceptTouchEvent(false)

                invalidate()
                performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }

        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun clearSignature() {
        signaturePath.reset()
        hasSignature = false
        onSignatureChanged?.invoke()
        invalidate()
    }
}

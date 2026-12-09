package com.example.isochecker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

class GamepadView(ctx: Context, private val accent: Int) : View(ctx) {
    private class Ctl(val id: String, val cx: Float, val cy: Float, val w: Float, val h: Float, val round: Boolean) {
        fun hit(x: Float, y: Float) =
            if (round) hypot(x - cx, y - cy) <= w / 2 else abs(x - cx) <= w / 2 && abs(y - cy) <= h / 2
    }

    private val ctls = ArrayList<Ctl>()
    private val pressed = HashSet<String>()
    private val owner = HashMap<Int, String>()
    private var lsx = 0f
    private var lsy = 0f
    private var rsx = 0f
    private var rsy = 0f
    private var status = "Touch the controller"

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    }
    private val path = Path()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        ctls.clear()
        val W = w.toFloat()
        val H = h.toFloat()
        val d = 0.17f * H
        val o = 0.78f * d
        val ax = 0.84f * W
        val ay = 0.56f * H
        ctls.add(Ctl("A", ax, ay + o, d, d, true))
        ctls.add(Ctl("B", ax + o, ay, d, d, true))
        ctls.add(Ctl("X", ax - o, ay, d, d, true))
        ctls.add(Ctl("Y", ax, ay - o, d, d, true))
        ctls.add(Ctl("LS", 0.17f * W, 0.56f * H, 0.34f * H, 0.34f * H, true))
        ctls.add(Ctl("RS", 0.66f * W, 0.74f * H, 0.34f * H, 0.34f * H, true))
        val a = 0.15f * H
        val dx = 0.34f * W
        val dy = 0.74f * H
        ctls.add(Ctl("UP", dx, dy - a, a, a, false))
        ctls.add(Ctl("DOWN", dx, dy + a, a, a, false))
        ctls.add(Ctl("LEFT", dx - a, dy, a, a, false))
        ctls.add(Ctl("RIGHT", dx + a, dy, a, a, false))
        ctls.add(Ctl("LT", 0.10f * W, 0.10f * H, 0.16f * W, 0.13f * H, false))
        ctls.add(Ctl("LB", 0.10f * W, 0.245f * H, 0.16f * W, 0.13f * H, false))
        ctls.add(Ctl("RT", 0.90f * W, 0.10f * H, 0.16f * W, 0.13f * H, false))
        ctls.add(Ctl("RB", 0.90f * W, 0.245f * H, 0.16f * W, 0.13f * H, false))
        ctls.add(Ctl("BACK", 0.42f * W, 0.30f * H, 0.09f * W, 0.09f * H, false))
        ctls.add(Ctl("START", 0.58f * W, 0.30f * H, 0.09f * W, 0.09f * H, false))
        ctls.add(Ctl("GUIDE", 0.50f * W, 0.22f * H, 0.12f * H, 0.12f * H, true))
    }

    private fun faceColor(id: String) = when (id) {
        "A" -> 0xFF22C55E.toInt()
        "B" -> 0xFFEF4444.toInt()
        "X" -> 0xFF3B82F6.toInt()
        else -> 0xFFEAB308.toInt()
    }

    override fun onDraw(c: Canvas) {
        stroke.strokeWidth = 0.008f * height
        for (ct in ctls) {
            val on = ct.id in pressed
            when (ct.id) {
                "LS", "RS" -> drawStick(c, ct, on)
                "A", "B", "X", "Y" -> {
                    val col = faceColor(ct.id)
                    fill.color = if (on) col else 0xFF111827.toInt()
                    stroke.color = col
                    c.drawCircle(ct.cx, ct.cy, ct.w / 2, fill)
                    c.drawCircle(ct.cx, ct.cy, ct.w / 2, stroke)
                    text.color = if (on) 0xFF0B1020.toInt() else col
                    text.textSize = 0.09f * height
                    c.drawText(ct.id, ct.cx, ct.cy + 0.032f * height, text)
                }
                "UP", "DOWN", "LEFT", "RIGHT" -> {
                    fill.color = if (on) accent else 0xFF111827.toInt()
                    stroke.color = accent
                    val r = RectF(ct.cx - ct.w / 2, ct.cy - ct.h / 2, ct.cx + ct.w / 2, ct.cy + ct.h / 2)
                    c.drawRoundRect(r, ct.w * 0.25f, ct.w * 0.25f, fill)
                    c.drawRoundRect(r, ct.w * 0.25f, ct.w * 0.25f, stroke)
                    fill.color = if (on) 0xFF0B1020.toInt() else accent
                    val t = ct.w * 0.25f
                    path.reset()
                    when (ct.id) {
                        "UP" -> { path.moveTo(ct.cx, ct.cy - t); path.lineTo(ct.cx - t, ct.cy + t); path.lineTo(ct.cx + t, ct.cy + t) }
                        "DOWN" -> { path.moveTo(ct.cx, ct.cy + t); path.lineTo(ct.cx - t, ct.cy - t); path.lineTo(ct.cx + t, ct.cy - t) }
                        "LEFT" -> { path.moveTo(ct.cx - t, ct.cy); path.lineTo(ct.cx + t, ct.cy - t); path.lineTo(ct.cx + t, ct.cy + t) }
                        else -> { path.moveTo(ct.cx + t, ct.cy); path.lineTo(ct.cx - t, ct.cy - t); path.lineTo(ct.cx - t, ct.cy + t) }
                    }
                    path.close()
                    c.drawPath(path, fill)
                }
                "GUIDE" -> {
                    fill.color = if (on) accent else 0xFF111827.toInt()
                    stroke.color = accent
                    c.drawCircle(ct.cx, ct.cy, ct.w / 2, fill)
                    c.drawCircle(ct.cx, ct.cy, ct.w / 2, stroke)
                    text.color = if (on) 0xFF0B1020.toInt() else accent
                    text.textSize = 0.06f * height
                    c.drawText("X", ct.cx, ct.cy + 0.021f * height, text)
                }
                else -> {
                    fill.color = if (on) accent else 0xFF111827.toInt()
                    stroke.color = accent
                    val r = RectF(ct.cx - ct.w / 2, ct.cy - ct.h / 2, ct.cx + ct.w / 2, ct.cy + ct.h / 2)
                    val rad = minOf(ct.w, ct.h) * 0.3f
                    c.drawRoundRect(r, rad, rad, fill)
                    c.drawRoundRect(r, rad, rad, stroke)
                    text.color = if (on) 0xFF0B1020.toInt() else 0xFFE5E7EB.toInt()
                    text.textSize = 0.05f * height
                    c.drawText(ct.id, ct.cx, ct.cy + 0.018f * height, text)
                }
            }
        }
        text.color = accent
        text.textSize = 0.045f * height
        c.drawText(status, width / 2f, 0.1f * height, text)
    }

    private fun drawStick(c: Canvas, ct: Ctl, on: Boolean) {
        val r = ct.w / 2
        val sx = if (ct.id == "LS") lsx else rsx
        val sy = if (ct.id == "LS") lsy else rsy
        fill.color = 0xFF0F172A.toInt()
        stroke.color = accent
        c.drawCircle(ct.cx, ct.cy, r, fill)
        c.drawCircle(ct.cx, ct.cy, r, stroke)
        stroke.color = 0x44FFFFFF
        c.drawCircle(ct.cx, ct.cy, r * 0.7f, stroke)
        val moving = on || abs(sx) > 0.05f || abs(sy) > 0.05f
        fill.color = if (moving) accent else 0xFF334155.toInt()
        c.drawCircle(ct.cx + sx * r * 0.55f, ct.cy + sy * r * 0.55f, r * 0.5f, fill)
        stroke.color = 0x88FFFFFF.toInt()
        c.drawCircle(ct.cx + sx * r * 0.55f, ct.cy + sy * r * 0.55f, r * 0.5f, stroke)
    }

    private fun stick(id: String, x: Float, y: Float) {
        val ct = ctls.firstOrNull { it.id == id } ?: return
        val r = ct.w / 2
        var vx = (x - ct.cx) / r
        var vy = (y - ct.cy) / r
        val len = hypot(vx, vy)
        if (len > 1f) { vx /= len; vy /= len }
        if (id == "LS") { lsx = vx; lsy = vy } else { rsx = vx; rsy = vy }
    }

    private fun report() {
        val parts = ArrayList<String>(pressed.sorted())
        if (abs(lsx) > 0.1f || abs(lsy) > 0.1f) parts.add("LS %.2f,%.2f".format(lsx, lsy))
        if (abs(rsx) > 0.1f || abs(rsy) > 0.1f) parts.add("RS %.2f,%.2f".format(rsx, rsy))
        status = if (parts.isEmpty()) "Touch the controller" else parts.joinToString("  +  ")
        invalidate()
    }

    private fun release(id: Int) {
        val cid = owner.remove(id) ?: return
        pressed.remove(cid)
        if (cid == "LS") { lsx = 0f; lsy = 0f }
        if (cid == "RS") { rsx = 0f; rsy = 0f }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val ct = ctls.firstOrNull { it.hit(e.getX(i), e.getY(i)) }
                if (ct != null) {
                    owner[e.getPointerId(i)] = ct.id
                    pressed.add(ct.id)
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    if (ct.id == "LS" || ct.id == "RS") stick(ct.id, e.getX(i), e.getY(i))
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val cid = owner[e.getPointerId(i)] ?: continue
                    if (cid == "LS" || cid == "RS") stick(cid, e.getX(i), e.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> release(e.getPointerId(e.actionIndex))
            MotionEvent.ACTION_CANCEL -> {
                owner.clear(); pressed.clear()
                lsx = 0f; lsy = 0f; rsx = 0f; rsy = 0f
            }
        }
        report()
        return true
    }

    /** Physical Bluetooth or USB gamepad buttons. */
    fun physicalKey(code: Int, down: Boolean): Boolean {
        val id = when (code) {
            KeyEvent.KEYCODE_BUTTON_A -> "A"
            KeyEvent.KEYCODE_BUTTON_B -> "B"
            KeyEvent.KEYCODE_BUTTON_X -> "X"
            KeyEvent.KEYCODE_BUTTON_Y -> "Y"
            KeyEvent.KEYCODE_BUTTON_L1 -> "LB"
            KeyEvent.KEYCODE_BUTTON_R1 -> "RB"
            KeyEvent.KEYCODE_BUTTON_L2 -> "LT"
            KeyEvent.KEYCODE_BUTTON_R2 -> "RT"
            KeyEvent.KEYCODE_BUTTON_START -> "START"
            KeyEvent.KEYCODE_BUTTON_SELECT -> "BACK"
            KeyEvent.KEYCODE_BUTTON_MODE -> "GUIDE"
            KeyEvent.KEYCODE_BUTTON_THUMBL -> "LS"
            KeyEvent.KEYCODE_BUTTON_THUMBR -> "RS"
            KeyEvent.KEYCODE_DPAD_UP -> "UP"
            KeyEvent.KEYCODE_DPAD_DOWN -> "DOWN"
            KeyEvent.KEYCODE_DPAD_LEFT -> "LEFT"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "RIGHT"
            else -> return false
        }
        if (down) pressed.add(id) else pressed.remove(id)
        report()
        return true
    }

    fun physicalMotion(e: MotionEvent): Boolean {
        if ((e.source and InputDevice.SOURCE_JOYSTICK) == 0 || e.actionMasked != MotionEvent.ACTION_MOVE) return false
        lsx = e.getAxisValue(MotionEvent.AXIS_X)
        lsy = e.getAxisValue(MotionEvent.AXIS_Y)
        rsx = e.getAxisValue(MotionEvent.AXIS_Z)
        rsy = e.getAxisValue(MotionEvent.AXIS_RZ)
        fun set(id: String, on: Boolean) { if (on) pressed.add(id) else pressed.remove(id) }
        set("LT", e.getAxisValue(MotionEvent.AXIS_LTRIGGER) > 0.5f)
        set("RT", e.getAxisValue(MotionEvent.AXIS_RTRIGGER) > 0.5f)
        val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
        set("LEFT", hx < -0.5f)
        set("RIGHT", hx > 0.5f)
        set("UP", hy < -0.5f)
        set("DOWN", hy > 0.5f)
        report()
        return true
    }
}

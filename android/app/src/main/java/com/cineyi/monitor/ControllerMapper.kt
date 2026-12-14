package com.cineyi.monitor

import android.content.Context
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

enum class CineAction(val prefKey: String, val label: String, val allowWhileRecording: Boolean = true) {
    REC_TOGGLE("rec_toggle", "Start / Stop REC", true),
    LUT_TOGGLE("lut_toggle", "Toggle LUT (709 / LOG)", true),
    FC_TOGGLE("fc_toggle", "Toggle False Color", true),
    MASK_NEXT("mask_next", "Cycle Framing Mask", true),
    DESQUEEZE_TOGGLE("desqueeze_toggle", "Toggle 1.33x Desqueeze", true),
    FEED_TOGGLE("feed_toggle", "Toggle Feed / Remote", true),
    FOCUS_ZOOM("focus_zoom", "Toggle 1:1 Focus Zoom", false),
    SHUTTER_NEXT("shutter_next", "Cycle Shutter Angle", true),
    ISO_UP("iso_up", "ISO + (Higher)", true),
    ISO_DOWN("iso_down", "ISO - (Lower)", true),
    WB_NEXT("wb_next", "Cycle White Balance", false),
    EV_UP("ev_up", "EV + (Brighter)", false),
    EV_DOWN("ev_down", "EV - (Darker)", false);
}

/**
 * Records and persists Joy-Con / Bluetooth controller button & stick-axis bindings
 * into SharedPreferences, supporting any keyCode or analog stick direction.
 */
class ControllerMapper(context: Context) {

    private val prefs = context.getSharedPreferences("cineyi_controller_map", Context.MODE_PRIVATE)
    private val activeAxes = HashSet<String>()

    fun getBinding(action: CineAction): String? {
        val v = prefs.getString(action.prefKey, null)
        return if (v.isNullOrBlank()) null else v
    }

    fun setBinding(action: CineAction, inputId: String?) {
        val ed = prefs.edit()
        if (inputId.isNullOrBlank()) {
            ed.remove(action.prefKey)
        } else {
            // Remove duplicate binding from any other action first
            for (a in CineAction.entries) {
                if (a != action && prefs.getString(a.prefKey, null) == inputId) {
                    ed.remove(a.prefKey)
                }
            }
            ed.putString(action.prefKey, inputId)
        }
        ed.apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    fun findActionForInput(inputId: String): CineAction? {
        for (a in CineAction.entries) {
            if (prefs.getString(a.prefKey, null) == inputId) return a
        }
        return null
    }

    /** Extract a stable input ID from a hardware KeyEvent (ignores Android system Back/Home/Power). */
    fun extractKeyInput(event: KeyEvent): String? {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_HOME ||
            code == KeyEvent.KEYCODE_POWER ||
            code == KeyEvent.KEYCODE_APP_SWITCH ||
            code == KeyEvent.KEYCODE_BACK
        ) return null
        return "KEY:$code"
    }

    /**
     * Extract newly-triggered stick/hat/trigger axis inputs from a MotionEvent,
     * with automatic edge-triggering (fires once per push until released below 0.35).
     */
    fun extractMotionInputs(event: MotionEvent): List<String> {
        if ((event.source and InputDevice.SOURCE_JOYSTICK) == 0 &&
            (event.source and InputDevice.SOURCE_GAMEPAD) == 0 &&
            (event.source and InputDevice.SOURCE_DPAD) == 0
        ) return emptyList()

        val axes = intArrayOf(
            MotionEvent.AXIS_X,
            MotionEvent.AXIS_Y,
            MotionEvent.AXIS_Z,
            MotionEvent.AXIS_RZ,
            MotionEvent.AXIS_HAT_X,
            MotionEvent.AXIS_HAT_Y,
            MotionEvent.AXIS_LTRIGGER,
            MotionEvent.AXIS_RTRIGGER
        )
        val triggered = mutableListOf<String>()
        for (axis in axes) {
            val v = event.getAxisValue(axis)
            val posId = "AXIS:$axis:+"
            val negId = "AXIS:$axis:-"

            if (v > 0.65f) {
                if (activeAxes.add(posId)) triggered.add(posId)
            } else if (v < 0.35f) {
                activeAxes.remove(posId)
            }

            if (v < -0.65f) {
                if (activeAxes.add(negId)) triggered.add(negId)
            } else if (v > -0.35f) {
                activeAxes.remove(negId)
            }
        }
        return triggered
    }

    fun formatBinding(inputId: String?): String {
        if (inputId.isNullOrBlank()) return "—"
        if (inputId.startsWith("KEY:")) {
            val code = inputId.removePrefix("KEY:").toIntOrNull() ?: return inputId
            return KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
        }
        if (inputId.startsWith("AXIS:")) {
            val parts = inputId.split(":")
            if (parts.size == 3) {
                val axis = parts[1].toIntOrNull() ?: return inputId
                val dir = parts[2]
                return when (axis) {
                    MotionEvent.AXIS_X -> if (dir == "+") "STICK_RIGHT" else "STICK_LEFT"
                    MotionEvent.AXIS_Y -> if (dir == "+") "STICK_DOWN" else "STICK_UP"
                    MotionEvent.AXIS_Z -> if (dir == "+") "RSTICK_RIGHT" else "RSTICK_LEFT"
                    MotionEvent.AXIS_RZ -> if (dir == "+") "RSTICK_DOWN" else "RSTICK_UP"
                    MotionEvent.AXIS_HAT_X -> if (dir == "+") "DPAD_RIGHT" else "DPAD_LEFT"
                    MotionEvent.AXIS_HAT_Y -> if (dir == "+") "DPAD_DOWN" else "DPAD_UP"
                    MotionEvent.AXIS_LTRIGGER -> "L_TRIGGER"
                    MotionEvent.AXIS_RTRIGGER -> "R_TRIGGER"
                    else -> "${MotionEvent.axisToString(axis)}$dir"
                }
            }
        }
        return inputId
    }
}

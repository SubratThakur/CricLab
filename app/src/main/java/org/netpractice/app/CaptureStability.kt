package org.netpractice.app

/** Prefer stabilization that works on the shared field of view. */
internal enum class CaptureStability(val label: String) {
    PREVIEW("Preview and video"), OPTICAL("Optical"), DEFAULT("Camera default");

    companion object {
        fun choices(fps: Int, constrained: Boolean, preview: Boolean, optical: Boolean) = buildList {
            // Optical stabilization preserves the shared view at high frame rates.
            if (!constrained && fps <= 30 && preview) add(PREVIEW)
            if (optical) add(OPTICAL)
            if (!constrained && fps > 30 && preview) add(PREVIEW)
            add(DEFAULT)
        }
    }
}

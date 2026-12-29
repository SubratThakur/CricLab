package org.netpractice.app

import java.io.File

internal enum class BallType { LEATHER, SYNTHETIC, TENNIS }
internal enum class BallColor { RED, WHITE, PINK, NEON }
internal data class BallProfile(val type: BallType, val color: BallColor) {
    val label get() = type.name.lowercase().replaceFirstChar { it.uppercase() } + " · " + color.name.lowercase()
}

// Metadata is part of the pending and final name. A mark retains its configuration
// even if settings change during the three-second follow-through or background analysis.
internal fun File.ballProfile(): BallProfile? {
    val fields = nameWithoutExtension.substringAfter("-ball-", "").split('-')
    if (fields.size < 2) return null
    return BallProfile(BallType.entries.find { it.name == fields[0] } ?: return null,
        BallColor.entries.find { it.name == fields[1] } ?: return null)
}
internal fun File.fieldRevision() = nameWithoutExtension.substringAfter("-field-", "").substringBefore('-').toIntOrNull()
internal fun File.hasImpactSound() = (nameWithoutExtension.substringAfterLast("-hit-", "").toIntOrNull() ?: 0) > 0

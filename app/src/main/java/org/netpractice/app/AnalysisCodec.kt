package org.netpractice.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Base64

/** Versioned compact per-clip measurements. Never persist source frames. */
internal object AnalysisCodec {
    fun encode(value: ClipAnalysis): String {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            // v7 prefixes the record with the upright frame aspect ratio.
            value.frameAspect?.let {
                require(it.isFinite() && it > 0)
                out.writeByte(7)
                out.writeFloat(it)
            }
            // v2 and v3 share a layout. Store either as pending until the report is recomputed.
            // v5 prefixes the existing record with a separate, unconfirmed review instant.
            value.deflectionMs?.let {
                require(it >= 0 && value.contactMs == null && value.shot == null)
                out.writeByte(5)
                out.writeLong(it)
            }
            out.writeByte(when (value.technique?.needsRefresh) {
                null -> 1
                true -> 2
                false -> if (value.technique.strokeMotion == null) 4 else 6
            })
            out.writeUTF(value.reason.take(512))
            out.writeFloat(value.confidence)
            out.writeLong(value.contactMs ?: -1)
            out.writeBoolean(value.shot != null)
            value.shot?.let {
                out.writeDouble(it.angle)
                out.writeDouble(it.distance)
                out.writeBoolean(it.aerial)
            }
            for (path in listOf(value.ball, value.bat)) {
                require(path.size <= 256)
                out.writeShort(path.size)
                path.forEach {
                    out.writeLong(it.timeMs)
                    out.writeFloat(it.x)
                    out.writeFloat(it.y)
                    out.writeFloat(it.confidence)
                }
            }
            value.technique?.let { report ->
                for (text in listOf(report.stroke, report.evidence, report.posture, report.footwork,
                    report.transfer, report.swing, report.feedback, report.drill)) {
                    out.writeUTF(text.orEmpty().take(1024))
                }
                out.writeLong(report.eventMs)
                out.writeInt(report.poseFrames)
                require(value.poses.size <= 255)
                out.writeByte(value.poses.size)
                for (pose in value.poses) {
                    out.writeLong(pose.timeMs)
                    require(pose.joints.size == 17)
                    for (joint in pose.joints) {
                        out.writeFloat(joint.x)
                        out.writeFloat(joint.y)
                        out.writeFloat(joint.confidence)
                    }
                }
                if (!report.needsRefresh) {
                    out.writeUTF(report.posePattern.orEmpty().take(1024))
                    report.strokeMotion?.let { motion ->
                        out.writeBoolean(motion.atContact)
                        motion.positions.forEach(out::writeFloat)
                    }
                }
            }
        }
        return Base64.getEncoder().encodeToString(bytes.toByteArray())
    }

    fun decode(text: String): ClipAnalysis? = try {
        require(text.length <= 131072)
        DataInputStream(ByteArrayInputStream(Base64.getDecoder().decode(text))).use { input ->
            val first = input.readUnsignedByte()
            val aspect = if (first == 7) input.readFloat().also { require(it.isFinite() && it > 0) } else null
            val header = if (aspect != null) input.readUnsignedByte() else first
            val deflection = if (header == 5) input.readLong().also { require(it >= 0) } else null
            val version = if (header == 5) input.readUnsignedByte() else header
            require(version in 1..4 || version == 6)
            val reason = input.readUTF()
            val confidence = input.readFloat().also { require(it in 0f..1f) }
            val time = input.readLong().takeIf { it >= 0 }
            val shot = if (input.readBoolean()) {
                Shot(input.readDouble(), input.readDouble(), input.readBoolean()).also { require(it.isValid()) }
            } else null
            fun points() = List(input.readUnsignedShort().also { require(it <= 256) }) {
                TrackPoint(input.readLong(),input.readFloat(),input.readFloat(),input.readFloat()).also {
                    require(it.timeMs >= 0 && it.x in 0f..1f && it.y in 0f..1f && it.confidence in 0f..1f)
                }
            }
            require(deflection == null || (time == null && shot == null))
            val base = ClipAnalysis(points(), points(), shot, confidence, reason, time, deflectionMs = deflection, frameAspect = aspect)
            if (version == 1) return base
            fun optional() = input.readUTF().ifEmpty { null }
            val report = TechniqueReport(optional(), input.readUTF(), optional(), optional(), optional(),
                optional(), input.readUTF(), input.readUTF(), input.readLong(), input.readInt(),
                needsRefresh = version in 2..3)
            require(report.eventMs >= 0 && report.poseFrames >= 0)
            val frames = List(input.readUnsignedByte()) {
                PoseFrame(input.readLong().also { require(it >= 0) }, List(17) {
                    Joint(input.readFloat(), input.readFloat(), input.readFloat()).also {
                        require(it.x in 0f..1f && it.y in 0f..1f && it.confidence in 0f..1f)
                    }
                })
            }
            val pattern = if (version >= 4) optional() else null
            val motion = if (version == 6) StrokeMotion(input.readBoolean(), List(6) { input.readFloat() }) else null
            base.copy(technique = report.copy(posePattern = pattern, strokeMotion = motion), poses = frames)
        }
    } catch (_: java.io.IOException) { null } catch (_: IllegalArgumentException) { null }
}

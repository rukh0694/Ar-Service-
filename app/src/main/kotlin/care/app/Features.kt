package care.app

/**
 * Build-time feature switches.
 * FACE_UI = true from Milestone D: Face Identity (YuNet + SFace, consent/enrollment,
 * encrypted templates) plus person detection, body Re-ID and unified tracking are
 * user-facing. Marker Mode remains the default and dependable path.
 */
object Features {
    const val FACE_UI = true
}

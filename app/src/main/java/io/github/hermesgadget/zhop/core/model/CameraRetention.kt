package io.github.hermesgadget.zhop.core.model

/**
 * Camera metadata is optional in a printer snapshot. Drivers may omit it while
 * a camera session is starting, while a status transport reconnects, or when a
 * best-effort webcam lookup fails. A missing value must not be interpreted as
 * "this printer has no camera" when the last known camera was live moments ago.
 */
internal val PrinterSnapshot.hasCamera: Boolean
    get() = cameraUrl != null || cameraStreamUrl != null || webcams.isNotEmpty()

/**
 * Keep the last known camera link through a short gap in camera metadata.
 *
 * The previous snapshot's timestamp is used as the observation time. This
 * deliberately expires so a camera that is actually removed from a printer
 * does not live forever in the UI. A new non-empty camera observation always
 * wins, including a new token or webcam URL.
 */
internal fun PrinterSnapshot.retainCamera(
    previous: PrinterSnapshot,
    now: Long = System.currentTimeMillis(),
    maxAgeMs: Long = CAMERA_RETENTION_MS,
): PrinterSnapshot {
    if (hasCamera || !previous.hasCamera) return this
    val age = now - previous.updatedAt
    if (age !in 0..maxAgeMs) return this
    return copy(
        cameraUrl = previous.cameraUrl,
        cameraStreamUrl = previous.cameraStreamUrl,
        cameraRotation = previous.cameraRotation,
        webcams = previous.webcams,
    )
}

internal const val CAMERA_RETENTION_MS: Long = 5 * 60_000L

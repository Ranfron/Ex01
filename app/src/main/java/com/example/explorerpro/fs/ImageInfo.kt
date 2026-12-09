// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.media.ExifInterface
import java.io.File
import java.util.Locale

/** What a picture's EXIF data says: when and how it was taken, and where. Reading uses ExifInterface. */
object ImageInfo {

    data class Facts(
        val taken: String?,
        val camera: String?,
        val exposureSeconds: Double,
        val aperture: Double,
        val iso: String?,
        val focalMm: Double,
        val width: Int,
        val height: Int,
        val latitude: Double?,
        val longitude: Double?
    )

    /**
     * Reads an EXIF GPS value such as "37/1,46/1,3000/100" with its letter (N, S, E or W) into decimal degrees.
     * Done by hand so it does not depend on which helper exists in the ExifInterface build we compile against.
     */
    private fun coordinate(value: String?, ref: String?): Double? {
        if (value.isNullOrBlank()) return null
        val parts = value.split(",").map { part ->
            val bits = part.trim().split("/")
            when (bits.size) {
                1 -> bits[0].trim().toDoubleOrNull() ?: return null
                2 -> {
                    val top = bits[0].trim().toDoubleOrNull() ?: return null
                    val bottom = bits[1].trim().toDoubleOrNull() ?: return null
                    if (bottom == 0.0) return null
                    top / bottom
                }
                else -> return null
            }
        }
        val degrees = parts[0] + parts.getOrElse(1) { 0.0 } / 60.0 + parts.getOrElse(2) { 0.0 } / 3600.0
        val sign = if (ref == "S" || ref == "W") -1.0 else 1.0
        return sign * degrees
    }

    @Suppress("DEPRECATION")
    fun read(file: File): Facts {
        val exif = ExifInterface(file.path)
        val lat = coordinate(exif.getAttribute("GPSLatitude"), exif.getAttribute("GPSLatitudeRef"))
        val lon = coordinate(exif.getAttribute("GPSLongitude"), exif.getAttribute("GPSLongitudeRef"))
        val camera = listOfNotNull(exif.getAttribute(ExifInterface.TAG_MAKE), exif.getAttribute(ExifInterface.TAG_MODEL))
            .joinToString(" ")
            .trim()
        return Facts(
            taken = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.takeIf { it.isNotBlank() },
            camera = camera.ifEmpty { null },
            exposureSeconds = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0),
            aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0),
            iso = exif.getAttribute("PhotographicSensitivity") ?: exif.getAttribute("ISOSpeedRatings"),
            focalMm = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0),
            width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0),
            height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0),
            latitude = lat,
            longitude = lon
        )
    }

    /** "2024:05:01 10:20:30" becomes "2024-05-01 10:20". Anything else is returned unchanged. */
    fun prettyTaken(raw: String): String {
        val match = Regex("""(\d{4}):(\d{2}):(\d{2}) (\d{2}):(\d{2})""").find(raw) ?: return raw
        val (year, month, day, hour, minute) = match.destructured
        return "$year-$month-$day $hour:$minute"
    }

    /** "1/125 s" for quick shots, "2.0 s" for long ones. */
    fun exposureText(seconds: Double): String =
        if (seconds >= 1) {
            String.format(Locale.US, "%.1f s", seconds)
        } else {
            "1/${Math.round(1 / seconds)} s"
        }

    fun apertureText(fNumber: Double): String = String.format(Locale.US, "f/%.1f", fNumber)

    fun focalText(mm: Double): String = String.format(Locale.US, "%.0f mm", mm)

    /** "48.8584° N, 2.2945° E" for people to read. */
    fun coordinates(latitude: Double, longitude: Double): String = String.format(
        Locale.US, "%.4f° %s, %.4f° %s",
        Math.abs(latitude), if (latitude >= 0) "N" else "S",
        Math.abs(longitude), if (longitude >= 0) "E" else "W"
    )

    /** "48.858400,2.294500" for a maps link. */
    fun mapQuery(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "%.6f,%.6f", latitude, longitude)
}

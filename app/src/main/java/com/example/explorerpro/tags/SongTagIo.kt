// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.tags

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.id3.valuepair.ImageFormats
import org.jaudiotagger.tag.images.ArtworkFactory
import org.jaudiotagger.tag.reference.PictureTypes
import org.jaudiotagger.tag.reference.ID3V2Version
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Reads and writes the tags of one song with jaudiotagger (LGPL-2.1+). Ported from Ordo Music. A write goes to a copy
 * first, the new tags are read back and checked, the original is kept as a backup, and only then the copy replaces the
 * file. If anything fails, the file stays as it was.
 */
object SongTagIo {

    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
        TagOptionSingleton.getInstance().apply {
            setAndroid(System.getProperty("java.vm.vendor").orEmpty().contains("Android", true))
            setID3V2Version(ID3V2Version.ID3_V23)
        }
    }

    fun isEditableFormat(file: File): Boolean = TagEditRules.isEditableFormat(file.extension)

    /**
     * The tags of several songs as one set for the editor: a field shows its value when every song has the same one, and is
     * empty when they differ (a change then sets it on all of them). A cover is shown only when every song has the same one.
     */
    fun merge(all: List<SongTags>): SongTags {
        if (all.isEmpty()) return SongTags(emptyMap(), null)
        val fields = TagField.entries.associateWith { field ->
            val values = all.map { it[field] }.toSet()
            if (values.size == 1) values.first() else ""
        }
        val first = all.first().cover
        val sameCover = all.all { song ->
            val c = song.cover
            if (c == null || first == null) c == null && first == null else c.data.contentEquals(first.data)
        }
        return SongTags(fields, if (sameCover) first else null)
    }

    /** Whether the songs hold different values for [field] (so the editor should say so). */
    fun differs(all: List<SongTags>, field: TagField): Boolean = all.map { it[field] }.toSet().size > 1

    /** "image/jpeg" or "image/png" from the first bytes of a picture; null for other data. */
    fun imageMime(bytes: ByteArray): String? = when {
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "image/jpeg"
        bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte() -> "image/png"
        else -> null
    }

    fun read(file: File): SongTags {
        val tag = AudioFileIO.read(file).tag
        val fields = TagField.entries.associateWith { field ->
            tag?.let { runCatching { it.getFirst(field.key) }.getOrNull() }.orEmpty().trim()
        }
        val artwork = tag?.firstArtwork
        val cover = artwork?.binaryData?.takeIf { it.isNotEmpty() }?.let { bytes ->
            Cover(bytes, artwork.mimeType?.takeIf(String::isNotBlank) ?: ImageFormats.getMimeTypeForBinarySignature(bytes))
        }
        return SongTags(fields, cover)
    }

    /** Writes [changes] to [file]. Returns the backup of the old file, which the caller may restore or delete. */
    fun write(file: File, changes: TagChanges, backupDir: File): File {
        val temp = File(file.parentFile, ".ep-tags-${UUID.randomUUID()}.${file.extension}")
        file.copyTo(temp)
        try {
            val audio = AudioFileIO.read(temp)
            val tag = audio.tagOrCreateAndSetDefault
            for ((field, value) in changes.fields) {
                if (value.isBlank()) tag.deleteField(field.key) else tag.setField(field.key, value.trim())
            }
            when (val cover = changes.cover) {
                CoverChange.Keep -> Unit
                CoverChange.Remove -> tag.deleteArtworkField()
                is CoverChange.Set -> {
                    tag.deleteArtworkField()
                    tag.setField(ArtworkFactory.getNew().apply {
                        binaryData = cover.cover.data
                        mimeType = cover.cover.mimeType
                        pictureType = PictureTypes.DEFAULT_ID
                    })
                }
            }
            audio.commit()
            verify(read(temp), changes)
            backupDir.mkdirs()
            val backup = File(backupDir, "${UUID.randomUUID()}.${file.extension}")
            file.copyTo(backup)
            try {
                replace(file, temp)
            } catch (e: ReplaceException) {
                if (e.originalInPlace) backup.delete()
                throw e
            }
            return backup
        } finally {
            temp.delete()
        }
    }

    fun restore(file: File, backup: File) {
        val temp = File(file.parentFile, ".ep-tags-${UUID.randomUUID()}.${file.extension}")
        try {
            backup.copyTo(temp)
            replace(file, temp)
        } finally {
            temp.delete()
        }
    }

    private fun replace(file: File, temp: File) {
        val old = File(file.parentFile, ".ep-old-${UUID.randomUUID()}.${file.extension}")
        if (!file.renameTo(old)) throw ReplaceException("Could not replace $file", originalInPlace = true)
        if (!temp.renameTo(file)) {
            val back = old.renameTo(file) ||
                runCatching { old.copyTo(file, overwrite = true) }.onSuccess { old.delete() }.isSuccess
            if (!back) throw ReplaceException("Could not replace $file; the original is kept as $old", originalInPlace = false)
            throw ReplaceException("Could not replace $file", originalInPlace = true)
        }
        old.delete()
    }

    private class ReplaceException(message: String, val originalInPlace: Boolean) : IOException(message)

    private fun verify(written: SongTags, changes: TagChanges) {
        when (val cover = changes.cover) {
            CoverChange.Keep -> Unit
            CoverChange.Remove -> if (written.cover != null) throw IOException("The cover is still there")
            is CoverChange.Set -> if (written.cover?.data?.contentEquals(cover.cover.data) != true) {
                throw IOException("The cover reads back differently")
            }
        }
        for ((field, value) in changes.fields) {
            val expected = value.trim()
            val actual = written[field]
            val same = if (field.numeric && expected.isNotEmpty()) {
                expected.toIntOrNull() == actual.toIntOrNull()
            } else {
                expected == actual
            }
            if (!same) throw IOException("$field reads back as \"$actual\", not \"$expected\"")
        }
    }

    /** The fields whose value differs from [original]. */
    fun changes(
        original: Map<TagField, String>,
        edited: Map<TagField, String>,
        cover: CoverChange = CoverChange.Keep,
    ): TagChanges =
        TagChanges(
            edited.filter { (field, value) -> value.trim() != original[field].orEmpty().trim() }
                .mapValues { it.value.trim() },
            cover,
        )

    fun validate(fields: Map<TagField, String>): Map<TagField, TagProblem> {
        val problems = mutableMapOf<TagField, TagProblem>()
        fields[TagField.YEAR]?.trim()?.takeIf { it.isNotEmpty() }?.let {
            if (!Regex("\\d{4}").matches(it)) problems[TagField.YEAR] = TagProblem.YEAR
        }
        for (field in listOf(TagField.TRACK, TagField.TRACK_TOTAL, TagField.DISC)) {
            val value = fields[field]?.trim().orEmpty()
            if (value.isNotEmpty() && (value.toIntOrNull() ?: 0) !in 1..999) problems[field] = TagProblem.NUMBER
        }
        val track = fields[TagField.TRACK]?.trim()?.toIntOrNull()
        val total = fields[TagField.TRACK_TOTAL]?.trim()?.toIntOrNull()
        if (track != null && total != null && track > total && TagField.TRACK !in problems) {
            problems[TagField.TRACK] = TagProblem.TRACK_ABOVE_TOTAL
        }
        return problems
    }
}

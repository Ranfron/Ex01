// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.tags

import org.jaudiotagger.tag.FieldKey

/** The tag fields the editor shows. [numeric] fields hold a number such as a track. */
enum class TagField(internal val key: FieldKey, val numeric: Boolean = false) {
    TITLE(FieldKey.TITLE),
    ARTIST(FieldKey.ARTIST),
    ALBUM(FieldKey.ALBUM),
    ALBUM_ARTIST(FieldKey.ALBUM_ARTIST),
    TRACK(FieldKey.TRACK, true),
    TRACK_TOTAL(FieldKey.TRACK_TOTAL, true),
    DISC(FieldKey.DISC_NO, true),
    YEAR(FieldKey.YEAR),
    GENRE(FieldKey.GENRE),
    LYRICS(FieldKey.LYRICS)
}

/** A front cover picture: its bytes and their type (image/jpeg or image/png). */
class Cover(val data: ByteArray, val mimeType: String)

data class SongTags(val fields: Map<TagField, String>, val cover: Cover? = null) {
    operator fun get(field: TagField): String = fields[field].orEmpty()
}

sealed class CoverChange {
    object Keep : CoverChange()
    object Remove : CoverChange()
    class Set(val cover: Cover) : CoverChange()
}

/** Only the fields the person changed (an empty value removes the field), and the cover change. */
class TagChanges(val fields: Map<TagField, String>, val cover: CoverChange = CoverChange.Keep) {
    val isEmpty: Boolean get() = fields.isEmpty() && cover is CoverChange.Keep
}

enum class TagProblem { YEAR, NUMBER, TRACK_ABOVE_TOTAL }

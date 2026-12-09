// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import com.example.explorerpro.R
import com.example.explorerpro.fs.Kind

/** Which icon and colour a kind of file gets in the list. */
object Icons {

    fun icon(kind: Kind): Int = when (kind) {
        Kind.FOLDER -> R.drawable.ic_folder
        Kind.IMAGE -> R.drawable.ic_image
        Kind.VIDEO -> R.drawable.ic_video
        Kind.AUDIO -> R.drawable.ic_audio
        Kind.ARCHIVE -> R.drawable.ic_archive
        Kind.APK -> R.drawable.ic_apk
        Kind.PDF -> R.drawable.ic_doc
        Kind.DOC -> R.drawable.ic_doc
        Kind.TEXT -> R.drawable.ic_doc
        Kind.OTHER -> R.drawable.ic_file
    }

    fun color(kind: Kind): Int = when (kind) {
        Kind.FOLDER -> R.color.kind_folder
        Kind.IMAGE -> R.color.kind_image
        Kind.VIDEO -> R.color.kind_video
        Kind.AUDIO -> R.color.kind_audio
        Kind.ARCHIVE -> R.color.kind_archive
        Kind.APK -> R.color.kind_apk
        Kind.PDF -> R.color.kind_pdf
        Kind.DOC -> R.color.kind_doc
        Kind.TEXT -> R.color.kind_text
        Kind.OTHER -> R.color.kind_other
    }
}

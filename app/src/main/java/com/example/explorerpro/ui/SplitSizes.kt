// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

/** The piece sizes offered for a split ZIP, in the same order as the `split_sizes` list in strings. */
object SplitSizes {
    private const val MB = 1024L * 1024

    /** 25 MB (mail), 100 MB, 650 MB (a CD), 1 GB, and just under 4 GB (the most a FAT32 card holds in one file). */
    val bytes = longArrayOf(25 * MB, 100 * MB, 650 * MB, 1024 * MB, 4096 * MB - 1)
}

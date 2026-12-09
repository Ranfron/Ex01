// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackLabelTest {

    @Test
    fun speedsReadTheWayPeopleWriteThem() {
        assertEquals("0.5", PlaybackSettings.label(0.5f))
        assertEquals("1", PlaybackSettings.label(1f))
        assertEquals("1.25", PlaybackSettings.label(1.25f))
        assertEquals("2", PlaybackSettings.label(2f))
    }
}

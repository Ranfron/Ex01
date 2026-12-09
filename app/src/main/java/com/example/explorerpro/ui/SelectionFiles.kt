// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import java.io.File

/**
 * The local files of the selected items. Granted-folder items are left out until their own actions exist
 * (Tier 1.4 and 1.5), so a selection that holds only granted-folder items gives an empty list.
 */
fun MainViewModel.selectedFiles(): List<File> = selectedEntries().mapNotNull { it.localFileOrNull }

package com.bettermifitness.sync.ui.hub

import androidx.compose.runtime.Composable

/**
 * Launches the platform file picker to read a local UTF-8 JSON file (e.g. a LaiYingDe backup export).
 */
@Composable
expect fun rememberLocalJsonFilePicker(
    onResult: (Result<String>) -> Unit,
): () -> Unit

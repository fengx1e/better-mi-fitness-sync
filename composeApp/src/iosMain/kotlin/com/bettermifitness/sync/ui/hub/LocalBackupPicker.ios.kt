package com.bettermifitness.sync.ui.hub

import androidx.compose.runtime.Composable

@Composable
actual fun rememberLocalJsonFilePicker(
    onResult: (Result<String>) -> Unit,
): () -> Unit = {
    onResult(Result.failure(UnsupportedOperationException("当前平台暂不支持本地文件导入")))
}

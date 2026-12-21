package com.bettermifitness.sync.ui.hub

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_LOCAL_JSON_BYTES = 64 * 1024 * 1024

@Composable
actual fun rememberLocalJsonFilePicker(
    onResult: (Result<String>) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: error("无法读取所选文件")
                    stream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > MAX_LOCAL_JSON_BYTES) {
                                error("文件体积超过 64 MB 上限")
                            }
                            out.write(buf, 0, n)
                        }
                        out.toByteArray().toString(StandardCharsets.UTF_8)
                    }
                }
            }
            onResult(readResult)
        }
    }
    return {
        launcher.launch(arrayOf("application/json", "text/plain", "*/*"))
    }
}

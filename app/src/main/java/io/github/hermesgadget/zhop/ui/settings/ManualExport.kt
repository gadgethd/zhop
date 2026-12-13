package io.github.hermesgadget.zhop.ui.settings

import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

// Owned by SettingsViewModel, never put a potentially sensitive export in saved instance state.
internal class ManualExport(private val scope: CoroutineScope) {
    private var pending: Deferred<Result<ByteArray>>? = null

    fun prepare(snapshot: suspend () -> String) {
        check(pending == null)
        pending = scope.async(Dispatchers.Default) {
            try { Result.success(snapshot().toByteArray()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
        }
    }

    fun cancel() {
        pending?.cancel()
        pending = null
    }

    suspend fun write(output: () -> OutputStream?, input: () -> InputStream?) {
        val request = checkNotNull(pending)
        pending = null
        val bytes = request.await().getOrThrow()
        check(bytes.isNotEmpty())
        withContext(Dispatchers.IO) {
            checkNotNull(output()).use { it.write(bytes) }
            // Some providers report success even when they truncate the document.
            checkNotNull(input()).buffered().use { stream ->
                for (byte in bytes) check(stream.read() == (byte.toInt() and 0xff))
                check(stream.read() == -1)
            }
        }
    }
}

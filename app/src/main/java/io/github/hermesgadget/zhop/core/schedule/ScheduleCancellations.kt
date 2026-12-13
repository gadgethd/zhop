package io.github.hermesgadget.zhop.core.schedule

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class CancelStatus { SAVING, COMMITTED, NO_LONGER_PENDING, WRITE_FAILED }
internal data class CancelRequest(val token: String, val status: CancelStatus)

internal class ScheduleCancellations(
    private val scope: CoroutineScope,
    private val cancel: suspend (ScheduledJob) -> Boolean,
) {
    private val requests = MutableStateFlow<Map<String, CancelRequest>>(emptyMap())
    val states = requests.asStateFlow()

    fun confirm(job: ScheduledJob) {
        val id = job.schedule.printerId
        val pending = CancelRequest(job.token, CancelStatus.SAVING)
        do {
            val before = requests.value
            if (before[id]?.status == CancelStatus.SAVING) return
        } while (!requests.compareAndSet(before, before + (id to pending)))
        // Enter the scheduler mutex queue immediately, but never inherit the Jobs tab's Job.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val status = try {
                if (cancel(job)) CancelStatus.COMMITTED else CancelStatus.NO_LONGER_PENDING
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { CancelStatus.WRITE_FAILED }
            requests.update { it + (id to pending.copy(status = status)) }
        }
    }

    fun acknowledge(id: String, request: CancelRequest) {
        requests.update { if (it[id] == request && request.status != CancelStatus.SAVING) it - id else it }
    }
}

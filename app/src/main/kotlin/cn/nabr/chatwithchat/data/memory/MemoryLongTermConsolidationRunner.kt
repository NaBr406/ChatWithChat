package cn.nabr.chatwithchat.data.memory

import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Runs a manually requested consolidation before handing any remaining work back to WorkManager. */
class MemoryLongTermConsolidationRunner @Inject constructor(
    private val scheduler: MemoryLongTermConsolidationScheduler,
    private val maintenanceScheduler: MemoryMaintenanceScheduler,
    private val processor: MemoryMaintenanceProcessor,
    private val workEnqueuer: MemoryMaintenanceWorkEnqueuer
) {
    suspend fun runNow(): MemoryLongTermConsolidationRunResult {
        return runPlanned(scheduler.scheduleNow(enqueueWork = false))
    }

    suspend fun forceNow(): MemoryLongTermConsolidationRunResult {
        return runPlanned(scheduler.scheduleForceNow(enqueueWork = false))
    }

    private suspend fun runPlanned(
        plan: MemoryLongTermPlanResult
    ): MemoryLongTermConsolidationRunResult {
        if (!plan.scheduled || plan.jobId == null) {
            val job = plan.jobId?.let { jobId -> maintenanceScheduler.getJob(jobId) }
            return MemoryLongTermConsolidationRunResult(
                plan = plan,
                finalJobStatus = job?.status,
                finalJobError = job?.lastError ?: job?.blockedReason
            )
        }

        var lastProcess: MemoryMaintenanceProcessResult? = null
        val family = MemoryMaintenanceJobFamily.SEMANTIC
        try {
            for (invocation in 0 until MAX_DIRECT_INVOCATIONS) {
                val job = maintenanceScheduler.getJob(plan.jobId) ?: break
                if (job.status != MemoryMaintenanceJobStatus.PENDING ||
                    job.nextRunAt?.let {
                        it > maintenanceScheduler.currentEpochSecond()
                    } == true
                ) {
                    break
                }
                val process = processor.processRunnableJobs(family, limit = 1, preferredJobId = plan.jobId)
                if (process.processedCount == 0) break
                lastProcess = process
            }
        } finally {
            // Register follow-up work even if the screen that launched the direct run has closed.
            withContext(NonCancellable) {
                if (maintenanceScheduler.hasRunnableJob(family)) {
                    workEnqueuer.enqueueWork(family)
                }
                maintenanceScheduler.nextScheduledDelaySeconds(family)?.let { delaySeconds ->
                    workEnqueuer.enqueueWork(family, delaySeconds)
                }
                maintenanceScheduler.nextRepairDelaySeconds()?.let { delaySeconds ->
                    workEnqueuer.enqueueWork(MemoryMaintenanceJobFamily.REPAIR, delaySeconds)
                }
            }
        }
        val finalJob = maintenanceScheduler.getJob(plan.jobId)
        return MemoryLongTermConsolidationRunResult(
            plan = plan,
            process = lastProcess,
            finalJobStatus = finalJob?.status,
            finalJobError = finalJob?.lastError ?: finalJob?.blockedReason
        )
    }

    private companion object {
        const val MAX_DIRECT_INVOCATIONS = 8
    }
}

data class MemoryLongTermConsolidationRunResult(
    val plan: MemoryLongTermPlanResult,
    val process: MemoryMaintenanceProcessResult? = null,
    val finalJobStatus: String? = null,
    val finalJobError: String? = null
)

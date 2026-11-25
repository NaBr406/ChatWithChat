package cn.nabr.chatwithchat.data.memory

import cn.nabr.chatwithchat.data.database.dao.MemoryMaintenanceJobDao
import cn.nabr.chatwithchat.data.database.entity.MemoryMaintenanceJob
import java.time.Clock
import java.util.UUID

class MemoryMaintenanceScheduler(
    private val jobDao: MemoryMaintenanceJobDao,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val eventSink: MemoryMaintenanceEventSink = MemoryMaintenanceEventSink.None
) {

    suspend fun enqueue(
        type: String,
        idempotencyKey: String,
        payloadJson: String,
        nextRunAt: Long? = null,
        jobId: String = UUID.randomUUID().toString(),
        generation: Long = 0
    ): MemoryMaintenanceJob {
        val persistedIdempotencyKey = persistedIdempotencyKey(type, idempotencyKey, generation)
        jobDao.getByIdempotencyKey(persistedIdempotencyKey)?.let { return it }

        val now = now()
        val job = MemoryMaintenanceJob(
            jobId = jobId,
            type = type,
            status = MemoryMaintenanceJobStatus.PENDING,
            idempotencyKey = persistedIdempotencyKey,
            payloadJson = payloadJson,
            attempts = 0,
            lastError = null,
            createdAt = now,
            startedAt = null,
            updatedAt = now,
            nextRunAt = nextRunAt,
            family = MemoryMaintenanceJobFamily.forType(type),
            generation = generation,
            rowVersion = 0,
            leaseOwner = null,
            leaseExpiresAt = null,
            retryCycle = 0,
            blockedReason = null,
            requeueCycle = 0,
            requeueIdempotencyKey = null,
            quarantineReason = null,
            recoveryDisposition = null
        )
        val inserted = jobDao.insertIgnore(job)
        if (inserted != -1L) return job

        return jobDao.getByIdempotencyKey(persistedIdempotencyKey)
            ?: jobDao.getById(jobId)
            ?: error("Memory maintenance job insert did not converge")
    }

    suspend fun claimNextRunnable(
        family: String,
        leaseOwner: String,
        now: Long = now()
    ): MemoryMaintenanceJob? {
        require(family in MemoryMaintenanceJobFamily.ALL) { "Unknown memory maintenance family: $family" }
        val claimed = jobDao.claimNextRunnable(
            family = family,
            leaseOwner = leaseOwner,
            now = now,
            leaseExpiresAt = now + leaseDurationSeconds(family)
        ) ?: return null
        emitStatusChanged(oldJob = null, newJob = claimed, occurredAt = now)
        return claimed
    }

    suspend fun claimRunnableJob(
        jobId: String,
        family: String,
        leaseOwner: String,
        now: Long = now()
    ): MemoryMaintenanceJob? {
        require(jobId.isNotBlank()) { "Memory maintenance job ID must not be blank" }
        require(family in MemoryMaintenanceJobFamily.ALL) { "Unknown memory maintenance family: $family" }
        val candidate = jobDao.getById(jobId)?.takeIf { job ->
            job.family == family &&
                job.status in RUNNABLE_JOB_STATUSES &&
                (job.nextRunAt ?: 0L) <= now
        } ?: return null
        val claimed = jobDao.claimRunnableCandidate(
            jobId = candidate.jobId,
            family = family,
            expectedStatus = candidate.status,
            expectedRowVersion = candidate.rowVersion,
            leaseOwner = leaseOwner,
            now = now,
            leaseExpiresAt = now + leaseDurationSeconds(family)
        )
        if (claimed != 1) return null
        return jobDao.getById(candidate.jobId)?.also { updated ->
            emitStatusChanged(oldJob = candidate, newJob = updated, occurredAt = now)
        }
    }

    suspend fun renewClaimedLease(
        job: MemoryMaintenanceJob,
        now: Long = now()
    ): MemoryMaintenanceJob {
        val leaseOwner = job.leaseOwner ?: throw MemoryMaintenanceLeaseLostException(job.jobId)
        val current = getLatestClaimedJob(job.jobId, leaseOwner)
            ?: throw MemoryMaintenanceLeaseLostException(job.jobId)
        val leaseExpiresAt = now + leaseDurationSeconds(current.family)
        return jobDao.renewLatestClaimedLease(
            jobId = current.jobId,
            leaseOwner = leaseOwner,
            now = now,
            leaseExpiresAt = leaseExpiresAt
        ) ?: throw MemoryMaintenanceLeaseLostException(current.jobId)
    }

    internal suspend fun scheduleInterruptedClaimRecovery(job: MemoryMaintenanceJob) {
        val leaseOwner = job.leaseOwner ?: return
        jobDao.shortenClaimedLease(job.jobId, leaseOwner, now() + INTERRUPTED_LEASE_GRACE_SECONDS)
    }

    suspend fun getLatestClaimedJob(
        jobId: String,
        leaseOwner: String
    ): MemoryMaintenanceJob? {
        require(jobId.isNotBlank()) { "Memory maintenance job ID must not be blank" }
        require(leaseOwner.isNotBlank()) { "Memory maintenance lease owner must not be blank" }
        return jobDao.getClaimedByIdAndLeaseOwner(jobId, leaseOwner)
    }

    suspend fun bindResolvedModel(
        job: MemoryMaintenanceJob,
        platformUid: String,
        modelId: String,
        resolvedAt: Long = now()
    ): MemoryMaintenanceJob {
        require(platformUid.isNotBlank()) { "Resolved platform UID must not be blank" }
        require(modelId.isNotBlank()) { "Resolved model ID must not be blank" }
        val existingPair = job.resolvedPlatformUid to job.resolvedModelId
        if (existingPair == (platformUid to modelId) && job.resolvedAt != null) return job
        check(job.resolvedPlatformUid == null && job.resolvedModelId == null && job.resolvedAt == null) {
            "Memory maintenance job is already bound to another model"
        }
        val leaseOwner = job.leaseOwner ?: throw MemoryMaintenanceLeaseLostException(job.jobId)
        val changed = jobDao.bindResolvedModelCas(
            jobId = job.jobId,
            leaseOwner = leaseOwner,
            expectedRowVersion = job.rowVersion,
            platformUid = platformUid,
            modelId = modelId,
            resolvedAt = resolvedAt
        )
        val current = checkNotNull(jobDao.getById(job.jobId))
        if (changed != 1) {
            check(
                current.resolvedPlatformUid == platformUid &&
                    current.resolvedModelId == modelId &&
                    current.resolvedAt != null
            ) { "Memory maintenance model binding changed before it could be persisted" }
        }
        return current
    }

    suspend fun nextScheduledRunAt(
        family: String,
        now: Long = now()
    ): Long? = jobDao.getEarliestFutureRunAtForFamily(family, now)

    suspend fun nextScheduledDelaySeconds(
        family: String,
        now: Long = now()
    ): Long? = nextScheduledRunAt(family, now)?.let { runAt -> (runAt - now).coerceAtLeast(0) }

    suspend fun hasRunnableJob(
        family: String,
        now: Long = now()
    ): Boolean = jobDao.hasRunnableJob(family, now)

    internal fun currentEpochSecond(): Long = now()

    suspend fun jobType(jobId: String): String? = jobDao.getById(jobId)?.type

    internal suspend fun getJob(jobId: String): MemoryMaintenanceJob? = jobDao.getById(jobId)

    internal suspend fun jobStatus(jobId: String): String? = jobDao.getById(jobId)?.status

    internal suspend fun isRecoveredSourceJobActive(jobId: String): Boolean {
        val job = jobDao.getById(jobId) ?: return false
        return job.status == MemoryMaintenanceJobStatus.RUNNING && job.hasActiveLease(now())
    }

    internal suspend fun needsRecoveredConflictFinalization(jobId: String, reason: String): Boolean {
        val job = jobDao.getById(jobId) ?: return false
        return !job.isFinalizedRecoveredConflict(reason) && !job.hasResolvedSemanticFailureDisposition()
    }

    /**
     * The last job in a semantic batch's requeue chain, which is the one currently holding its
     * frozen turn claims. Recovery finalizes a batch through this job so a scheduled requeue does
     * not leave the consumed turns claimed behind it.
     */
    internal suspend fun latestRequeuedJobId(jobId: String): String {
        var current = jobDao.getById(jobId) ?: return jobId
        repeat(MAX_SEMANTIC_REQUEUE_CYCLES) {
            if (current.recoveryDisposition != MemoryMaintenanceJobRecoveryDisposition.REQUEUE_SCHEDULED) {
                return current.jobId
            }
            val successorKey = current.requeueIdempotencyKey ?: return current.jobId
            current = jobDao.getByIdempotencyKey(successorKey) ?: return current.jobId
        }
        return current.jobId
    }

    suspend fun nextRepairWakeAt(now: Long = now()): Long? = listOfNotNull(
        nextScheduledRunAt(MemoryMaintenanceJobFamily.REPAIR, now),
        jobDao.getEarliestLeaseExpiry(now)
    ).minOrNull()

    suspend fun nextRepairDelaySeconds(now: Long = now()): Long? =
        nextRepairWakeAt(now)?.let { runAt -> (runAt - now).coerceAtLeast(0) }

    suspend fun retryManually(jobId: String): MemoryMaintenanceJob? {
        val job = jobDao.getById(jobId) ?: return null
        if (job.status !in MANUALLY_RETRYABLE_STATUSES) return null
        val now = now()
        val changed = jobDao.transitionUnclaimedJob(
            jobId = job.jobId,
            expectedStatus = job.status,
            expectedRowVersion = job.rowVersion,
            newStatus = MemoryMaintenanceJobStatus.PENDING,
            attempts = 0,
            retryCycle = job.retryCycle + 1,
            lastError = null,
            blockedReason = null,
            updatedAt = now,
            nextRunAt = now
        )
        if (changed != 1) return null
        val updated = checkNotNull(jobDao.getById(job.jobId))
        emitStatusChanged(job, updated, now)
        return updated
    }

    suspend fun markSucceeded(job: MemoryMaintenanceJob): MemoryMaintenanceJob =
        transitionClaimed(
            job = job,
            status = MemoryMaintenanceJobStatus.SUCCEEDED,
            lastError = null,
            blockedReason = null,
            nextRunAt = null
        )

    suspend fun deferClaimedWithoutRetry(
        job: MemoryMaintenanceJob,
        nextRunAt: Long? = null
    ): MemoryMaintenanceJob {
        val leaseOwner = job.leaseOwner ?: throw MemoryMaintenanceLeaseLostException(job.jobId)
        val current = getLatestClaimedJob(job.jobId, leaseOwner)
            ?: throw MemoryMaintenanceLeaseLostException(job.jobId)
        require(current.attempts > 0) { "A claimed memory maintenance job must have a positive attempt" }
        val timestamp = now()
        val resolvedNextRunAt = nextRunAt ?: timestamp
        require(resolvedNextRunAt >= timestamp) { "Deferred memory maintenance work cannot run in the past" }
        val changed = jobDao.deferClaimedJobWithoutRetry(
            jobId = current.jobId,
            leaseOwner = leaseOwner,
            expectedRowVersion = current.rowVersion,
            updatedAt = timestamp,
            nextRunAt = resolvedNextRunAt
        )
        if (changed != 1) throw MemoryMaintenanceLeaseLostException(current.jobId)
        val updated = checkNotNull(jobDao.getById(current.jobId))
        check(updated.attempts == current.attempts - 1) {
            "Deferred memory maintenance work consumed an automatic retry attempt"
        }
        emitStatusChanged(current, updated, timestamp)
        return updated
    }

    suspend fun markRecoveredSucceeded(jobId: String): MemoryRecoveredJobDisposition {
        val job = jobDao.getById(jobId) ?: return MemoryRecoveredJobDisposition.MISSING
        if (job.status == MemoryMaintenanceJobStatus.SUCCEEDED) return MemoryRecoveredJobDisposition.SUCCEEDED
        if (job.status == MemoryMaintenanceJobStatus.RUNNING) {
            if (job.hasActiveLease(now())) return MemoryRecoveredJobDisposition.ACTIVE
            return transitionExpiredRecovered(
                job = job,
                status = MemoryMaintenanceJobStatus.SUCCEEDED,
                lastError = null,
                blockedReason = null
            )
        }
        transitionUnclaimed(
            job = job,
            status = MemoryMaintenanceJobStatus.SUCCEEDED,
            lastError = null,
            blockedReason = null,
            nextRunAt = null
        )
        return MemoryRecoveredJobDisposition.SUCCEEDED
    }

    suspend fun markRecoveredTerminal(
        jobId: String,
        reason: String
    ): MemoryRecoveredJobDisposition {
        val job = jobDao.getById(jobId) ?: return MemoryRecoveredJobDisposition.MISSING
        if (job.status == MemoryMaintenanceJobStatus.RUNNING) {
            if (job.hasActiveLease(now())) return MemoryRecoveredJobDisposition.ACTIVE
            return transitionExpiredRecovered(
                job = job,
                status = MemoryMaintenanceJobStatus.FAILED_TERMINAL,
                lastError = reason,
                blockedReason = reason
            )
        }
        if (
            job.status == MemoryMaintenanceJobStatus.SUCCEEDED ||
            job.status == MemoryMaintenanceJobStatus.FAILED_TERMINAL
        ) {
            return MemoryRecoveredJobDisposition.SUCCEEDED
        }
        transitionUnclaimed(
            job = job,
            status = MemoryMaintenanceJobStatus.FAILED_TERMINAL,
            lastError = reason,
            blockedReason = reason,
            nextRunAt = null
        )
        return MemoryRecoveredJobDisposition.SUCCEEDED
    }

    suspend fun markGenerationAwareTerminal(
        type: String,
        idempotencyKey: String,
        generation: Long,
        reason: String
    ): MemoryRecoveredJobDisposition {
        val persistedKey = persistedIdempotencyKey(type, idempotencyKey, generation)
        val job = jobDao.getByIdempotencyKey(persistedKey)
            ?: return MemoryRecoveredJobDisposition.MISSING
        return markRecoveredConflict(job.jobId, reason)
    }

    suspend fun markRecoveredConflict(
        jobId: String,
        reason: String
    ): MemoryRecoveredJobDisposition {
        val job = jobDao.getById(jobId) ?: return MemoryRecoveredJobDisposition.MISSING
        if (job.status == MemoryMaintenanceJobStatus.RUNNING) {
            if (job.hasActiveLease(now())) return MemoryRecoveredJobDisposition.ACTIVE
            return transitionExpiredRecovered(
                job = job,
                status = MemoryMaintenanceJobStatus.FAILED_TERMINAL,
                lastError = reason,
                blockedReason = reason
            )
        }
        if (job.isFinalizedRecoveredConflict(reason)) {
            return MemoryRecoveredJobDisposition.SUCCEEDED
        }
        transitionUnclaimed(
            job = job,
            status = MemoryMaintenanceJobStatus.FAILED_TERMINAL,
            lastError = reason,
            blockedReason = reason,
            nextRunAt = null
        )
        return MemoryRecoveredJobDisposition.SUCCEEDED
    }

    private fun MemoryMaintenanceJob.isFinalizedRecoveredConflict(reason: String): Boolean =
        status == MemoryMaintenanceJobStatus.FAILED_TERMINAL &&
            lastError == reason &&
            blockedReason == reason &&
            startedAt == null &&
            nextRunAt == null &&
            leaseOwner == null &&
            leaseExpiresAt == null

    private fun MemoryMaintenanceJob.hasResolvedSemanticFailureDisposition(): Boolean =
        isSemanticTurnBatch() &&
            recoveryDisposition in setOf(
                MemoryMaintenanceJobRecoveryDisposition.REQUEUE_SCHEDULED,
                MemoryMaintenanceJobRecoveryDisposition.QUARANTINED
            )

    private fun MemoryMaintenanceJob.hasActiveLease(now: Long): Boolean =
        !leaseOwner.isNullOrBlank() && leaseExpiresAt?.let { expiresAt -> expiresAt > now } == true

    private suspend fun transitionExpiredRecovered(
        job: MemoryMaintenanceJob,
        status: String,
        lastError: String?,
        blockedReason: String?
    ): MemoryRecoveredJobDisposition {
        val now = now()
        val changed = jobDao.reclaimExpiredLease(
            jobId = job.jobId,
            expectedLeaseOwner = job.leaseOwner,
            expectedRowVersion = job.rowVersion,
            now = now,
            newStatus = status,
            lastError = lastError?.take(MAX_ERROR_LENGTH),
            blockedReason = blockedReason?.take(MAX_ERROR_LENGTH),
            updatedAt = now,
            nextRunAt = null
        )
        if (changed != 1) {
            val current = jobDao.getById(job.jobId) ?: return MemoryRecoveredJobDisposition.MISSING
            if (current.status == MemoryMaintenanceJobStatus.RUNNING && current.hasActiveLease(now)) {
                return MemoryRecoveredJobDisposition.ACTIVE
            }
            if (
                current.status == MemoryMaintenanceJobStatus.SUCCEEDED &&
                status == MemoryMaintenanceJobStatus.SUCCEEDED
            ) {
                return MemoryRecoveredJobDisposition.SUCCEEDED
            }
            if (
                status == MemoryMaintenanceJobStatus.FAILED_TERMINAL &&
                current.isFinalizedRecoveredConflict(checkNotNull(lastError))
            ) {
                return MemoryRecoveredJobDisposition.SUCCEEDED
            }
            throw MemoryMaintenanceLeaseLostException(job.jobId)
        }
        val updated = checkNotNull(jobDao.getById(job.jobId))
        emitStatusChanged(job, updated, now)
        return MemoryRecoveredJobDisposition.SUCCEEDED
    }

    suspend fun markFailedRetryable(
        job: MemoryMaintenanceJob,
        error: String
    ): MemoryMaintenanceJob {
        val policy = retryPolicy(job.family)
        if (job.attempts >= policy.maxAutomaticAttempts) {
            if (job.isSemanticTurnBatch()) {
                return requeueSemanticBatch(job, error)
            }
            return transitionClaimed(
                job = job,
                status = policy.exhaustedStatus,
                lastError = error,
                blockedReason = error,
                nextRunAt = null
            )
        }
        return transitionClaimed(
            job = job,
            status = MemoryMaintenanceJobStatus.FAILED_RETRYABLE,
            lastError = error,
            blockedReason = null,
            nextRunAt = now() + policy.delayAfterAttempt(job.attempts)
        )
    }

    suspend fun markFailedTerminal(
        job: MemoryMaintenanceJob,
        error: String
    ): MemoryMaintenanceJob = if (job.isSemanticTurnBatch()) {
        requeueSemanticBatch(job, error)
    } else transition(
        job = job,
        status = MemoryMaintenanceJobStatus.FAILED_TERMINAL,
        lastError = error,
        blockedReason = error,
        nextRunAt = null
    )

    private suspend fun requeueSemanticBatch(
        job: MemoryMaintenanceJob,
        error: String
    ): MemoryMaintenanceJob {
        val current = getLatestClaimedJob(job.jobId, checkNotNull(job.leaseOwner))
            ?: throw MemoryMaintenanceLeaseLostException(job.jobId)
        val now = now()
        val nextCycle = current.requeueCycle + 1
        if (nextCycle > MAX_SEMANTIC_REQUEUE_CYCLES) {
            jobDao.releaseAndQuarantineClaimedSemanticJob(
                job = current,
                lastError = error.take(MAX_ERROR_LENGTH),
                quarantineReason = error.take(MAX_ERROR_LENGTH),
                updatedAt = now
            )
        } else {
            val nextJob = requeueJob(current, nextCycle, now)
            jobDao.releaseAndRequeueClaimedSemanticJob(current, nextJob, error.take(MAX_ERROR_LENGTH), now)
        }
        val updated = checkNotNull(jobDao.getById(current.jobId))
        emitStatusChanged(current, updated, now)
        return updated
    }

    private suspend fun requeueExpiredSemanticBatch(
        job: MemoryMaintenanceJob,
        error: String,
        now: Long
    ) {
        val nextCycle = job.requeueCycle + 1
        if (nextCycle > MAX_SEMANTIC_REQUEUE_CYCLES) {
            jobDao.releaseAndQuarantineExpiredSemanticJob(
                job = job,
                lastError = error.take(MAX_ERROR_LENGTH),
                quarantineReason = error.take(MAX_ERROR_LENGTH),
                updatedAt = now
            )
        } else {
            val nextJob = requeueJob(job, nextCycle, now)
            jobDao.releaseAndRequeueExpiredSemanticJob(
                job = job,
                nextJob = nextJob,
                lastError = error.take(MAX_ERROR_LENGTH),
                updatedAt = now
            )
        }
        jobDao.getById(job.jobId)?.let { updated -> emitStatusChanged(job, updated, now) }
    }

    private fun requeueJob(
        job: MemoryMaintenanceJob,
        nextCycle: Int,
        now: Long
    ): MemoryMaintenanceJob {
        val idempotencyKey = requeueKey(job.idempotencyKey, nextCycle)
        return job.copy(
            jobId = requeueKey(job.jobId, nextCycle),
            status = MemoryMaintenanceJobStatus.PENDING,
            idempotencyKey = idempotencyKey,
            attempts = 0,
            lastError = null,
            startedAt = null,
            updatedAt = now,
            nextRunAt = now + SEMANTIC_REQUEUE_DELAY_SECONDS,
            rowVersion = 0,
            leaseOwner = null,
            leaseExpiresAt = null,
            retryCycle = 0,
            blockedReason = null,
            requeueCycle = nextCycle,
            requeueIdempotencyKey = idempotencyKey,
            quarantineReason = null,
            recoveryDisposition = null
        )
    }

    /**
     * Old releases could leave a terminal semantic batch holding turn claims indefinitely. They
     * are made visible, manually retryable quarantines during startup repair, never auto-retried.
     */
    suspend fun recoverLegacyTerminalSemanticBatches(limit: Int = DEFAULT_VISIBLE_LIMIT): Int {
        val now = now()
        return jobDao.getLegacyTerminalSemanticBatchJobs(limit).count { job ->
            val recovered = runCatching {
                jobDao.recoverLegacyTerminalSemanticBatch(job, now)
            }.isSuccess
            if (recovered) {
                jobDao.getById(job.jobId)?.let { updated -> emitStatusChanged(job, updated, now) }
            }
            recovered
        }
    }

    private fun MemoryMaintenanceJob.isSemanticTurnBatch(): Boolean =
        family == MemoryMaintenanceJobFamily.SEMANTIC &&
            type == MemoryMaintenanceJobType.CONSOLIDATE_TURN_BATCH

    suspend fun markBlockedDependency(
        job: MemoryMaintenanceJob,
        reason: String
    ): MemoryMaintenanceJob = transition(
        job = job,
        status = MemoryMaintenanceJobStatus.BLOCKED_DEPENDENCY,
        lastError = reason,
        blockedReason = reason,
        nextRunAt = null
    )

    suspend fun markDismissed(
        job: MemoryMaintenanceJob,
        reason: String? = null
    ): MemoryMaintenanceJob = transition(
        job = job,
        status = MemoryMaintenanceJobStatus.DISMISSED,
        lastError = reason,
        blockedReason = null,
        nextRunAt = null
    )

    suspend fun resetExpiredRunningJobs(
        limit: Int = DEFAULT_EXPIRED_LEASE_LIMIT,
        now: Long = now()
    ): Int {
        var resetCount = 0
        jobDao.getExpiredLeases(now = now, limit = limit).forEach { job ->
            val policy = retryPolicy(job.family)
            val exhausted = job.attempts >= policy.maxAutomaticAttempts
            if (exhausted && job.isSemanticTurnBatch()) {
                requeueExpiredSemanticBatch(job, MEMORY_JOB_LEASE_EXPIRED, now)
                resetCount += 1
                return@forEach
            }
            val status = if (exhausted) policy.exhaustedStatus else MemoryMaintenanceJobStatus.FAILED_RETRYABLE
            val reason = MEMORY_JOB_LEASE_EXPIRED
            val changed = jobDao.reclaimExpiredLease(
                jobId = job.jobId,
                expectedLeaseOwner = job.leaseOwner,
                expectedRowVersion = job.rowVersion,
                now = now,
                newStatus = status,
                lastError = reason,
                blockedReason = reason.takeIf { exhausted },
                updatedAt = now,
                nextRunAt = now.takeUnless { exhausted }
            )
            if (changed == 1) {
                resetCount += 1
                jobDao.getById(job.jobId)?.let { updated -> emitStatusChanged(job, updated, now) }
            }
        }
        return resetCount
    }

    /** Reclaims one dead worker lease without scanning unrelated maintenance families. */
    suspend fun resetExpiredRunningJob(jobId: String): MemoryMaintenanceJob? {
        val job = jobDao.getById(jobId) ?: return null
        val now = now()
        if (
            job.status != MemoryMaintenanceJobStatus.RUNNING ||
            job.leaseExpiresAt?.let { expiresAt -> expiresAt > now } == true
        ) {
            return job
        }
        val policy = retryPolicy(job.family)
        val exhausted = job.attempts >= policy.maxAutomaticAttempts
        val reason = MEMORY_JOB_LEASE_EXPIRED
        if (exhausted && job.isSemanticTurnBatch()) {
            requeueExpiredSemanticBatch(job, reason, now)
            return jobDao.getById(job.jobId)
        }
        val changed = jobDao.reclaimExpiredLease(
            jobId = job.jobId,
            expectedLeaseOwner = job.leaseOwner,
            expectedRowVersion = job.rowVersion,
            now = now,
            newStatus = if (exhausted) policy.exhaustedStatus else MemoryMaintenanceJobStatus.FAILED_RETRYABLE,
            lastError = reason,
            blockedReason = reason.takeIf { exhausted },
            updatedAt = now,
            nextRunAt = now.takeUnless { exhausted }
        )
        if (changed != 1) return jobDao.getById(jobId)
        val updated = checkNotNull(jobDao.getById(jobId))
        emitStatusChanged(job, updated, now)
        return updated
    }

    suspend fun reopenWaitingRepairJobs(limit: Int = DEFAULT_VISIBLE_LIMIT): Int = jobDao.getReopenableLocalJobs(limit).count { job -> retryManually(job.jobId) != null }

    suspend fun reopenMemoryModelBlockedJobs(limit: Int = DEFAULT_VISIBLE_LIMIT): Int {
        val now = now()
        val failureReasons = MemoryModelUnavailableReason.entries.map(MemoryModelUnavailableReason::code)
        return jobDao.getReopenableMemoryModelBlockedJobs(failureReasons, limit).count { job ->
            val changed = jobDao.transitionUnclaimedJob(
                jobId = job.jobId,
                expectedStatus = job.status,
                expectedRowVersion = job.rowVersion,
                newStatus = MemoryMaintenanceJobStatus.PENDING,
                attempts = 0,
                retryCycle = job.retryCycle + 1,
                lastError = null,
                blockedReason = null,
                updatedAt = now,
                nextRunAt = now
            )
            if (changed == 1) {
                val updated = checkNotNull(jobDao.getById(job.jobId))
                emitStatusChanged(job, updated, now)
                true
            } else {
                false
            }
        }
    }

    suspend fun reviveLocalJob(jobId: String): MemoryMaintenanceJob? {
        val job = jobDao.getById(jobId) ?: return null
        if (job.family !in setOf(MemoryMaintenanceJobFamily.INDEX, MemoryMaintenanceJobFamily.REPAIR)) return null
        if (
            job.status in setOf(
                MemoryMaintenanceJobStatus.PENDING,
                MemoryMaintenanceJobStatus.RUNNING,
                MemoryMaintenanceJobStatus.FAILED_RETRYABLE
            )
        ) {
            return job
        }
        val now = now()
        val changed = jobDao.transitionUnclaimedJob(
            jobId = job.jobId,
            expectedStatus = job.status,
            expectedRowVersion = job.rowVersion,
            newStatus = MemoryMaintenanceJobStatus.PENDING,
            attempts = 0,
            retryCycle = job.retryCycle + 1,
            lastError = null,
            blockedReason = null,
            updatedAt = now,
            nextRunAt = now
        )
        if (changed != 1) return jobDao.getById(job.jobId)
        val updated = checkNotNull(jobDao.getById(job.jobId))
        emitStatusChanged(job, updated, now)
        return updated
    }

    suspend fun reviveDismissedDailyDistillation(jobId: String): MemoryMaintenanceJob? = reviveDismissedJob(jobId, MemoryMaintenanceJobType.DISTILL_DAILY_NOTES)

    suspend fun reviveDismissedDailyPlan(jobId: String): MemoryMaintenanceJob? = reviveDismissedJob(jobId, MemoryMaintenanceJobType.PLAN_DAILY_DISTILLATION)

    suspend fun reviveDismissedLongTermConsolidation(jobId: String): MemoryMaintenanceJob? = reviveDismissedJob(
        jobId,
        MemoryMaintenanceJobType.CONSOLIDATE_LONG_TERM_MEMORY
    )

    private suspend fun reviveDismissedJob(
        jobId: String,
        expectedType: String
    ): MemoryMaintenanceJob? {
        val job = jobDao.getById(jobId) ?: return null
        if (
            job.type != expectedType ||
            job.status != MemoryMaintenanceJobStatus.DISMISSED ||
            job.lastError != "memory_disabled"
        ) {
            return job
        }
        val now = now()
        val changed = jobDao.transitionUnclaimedJob(
            jobId = job.jobId,
            expectedStatus = job.status,
            expectedRowVersion = job.rowVersion,
            newStatus = MemoryMaintenanceJobStatus.PENDING,
            attempts = 0,
            retryCycle = job.retryCycle + 1,
            lastError = null,
            blockedReason = null,
            updatedAt = now,
            nextRunAt = now
        )
        if (changed != 1) return jobDao.getById(job.jobId)
        val updated = checkNotNull(jobDao.getById(job.jobId))
        emitStatusChanged(job, updated, now)
        return updated
    }

    private suspend fun transition(
        job: MemoryMaintenanceJob,
        status: String,
        lastError: String?,
        blockedReason: String?,
        nextRunAt: Long?
    ): MemoryMaintenanceJob = if (job.status == MemoryMaintenanceJobStatus.RUNNING) {
        transitionClaimed(job, status, lastError, blockedReason, nextRunAt)
    } else {
        transitionUnclaimed(job, status, lastError, blockedReason, nextRunAt)
    }

    private suspend fun transitionClaimed(
        job: MemoryMaintenanceJob,
        status: String,
        lastError: String?,
        blockedReason: String?,
        nextRunAt: Long?
    ): MemoryMaintenanceJob {
        val leaseOwner = job.leaseOwner ?: throw MemoryMaintenanceLeaseLostException(job.jobId)
        val current = getLatestClaimedJob(job.jobId, leaseOwner)
            ?: throw MemoryMaintenanceLeaseLostException(job.jobId)
        val now = now()
        val changed = jobDao.transitionClaimedJob(
            jobId = current.jobId,
            leaseOwner = leaseOwner,
            expectedRowVersion = current.rowVersion,
            newStatus = status,
            lastError = lastError?.take(MAX_ERROR_LENGTH),
            blockedReason = blockedReason?.take(MAX_ERROR_LENGTH),
            updatedAt = now,
            nextRunAt = nextRunAt
        )
        if (changed != 1) throw MemoryMaintenanceLeaseLostException(current.jobId)
        val updated = checkNotNull(jobDao.getById(current.jobId))
        emitStatusChanged(current, updated, now)
        return updated
    }

    private suspend fun transitionUnclaimed(
        job: MemoryMaintenanceJob,
        status: String,
        lastError: String?,
        blockedReason: String?,
        nextRunAt: Long?
    ): MemoryMaintenanceJob {
        val now = now()
        val changed = jobDao.transitionUnclaimedJob(
            jobId = job.jobId,
            expectedStatus = job.status,
            expectedRowVersion = job.rowVersion,
            newStatus = status,
            attempts = job.attempts,
            retryCycle = job.retryCycle,
            lastError = lastError?.take(MAX_ERROR_LENGTH),
            blockedReason = blockedReason?.take(MAX_ERROR_LENGTH),
            updatedAt = now,
            nextRunAt = nextRunAt
        )
        if (changed != 1) throw MemoryMaintenanceLeaseLostException(job.jobId)
        val updated = checkNotNull(jobDao.getById(job.jobId))
        emitStatusChanged(job, updated, now)
        return updated
    }

    private fun retryPolicy(family: String): MemoryMaintenanceRetryPolicy = when (family) {
        MemoryMaintenanceJobFamily.SEMANTIC -> SEMANTIC_RETRY_POLICY
        MemoryMaintenanceJobFamily.INDEX,
        MemoryMaintenanceJobFamily.REPAIR -> LOCAL_RETRY_POLICY
        else -> LOCAL_RETRY_POLICY
    }

    private fun leaseDurationSeconds(family: String): Long = when (family) {
        MemoryMaintenanceJobFamily.SEMANTIC -> SEMANTIC_LEASE_SECONDS
        else -> LOCAL_LEASE_SECONDS
    }

    private fun persistedIdempotencyKey(type: String, idempotencyKey: String, generation: Long): String {
        if (type !in GENERATION_AWARE_TYPES) return idempotencyKey
        require(generation > 0) { "$type requires a positive corpus generation" }
        return "$idempotencyKey:generation:$generation"
    }

    private fun now(): Long = clock.instant().epochSecond

    private suspend fun emitStatusChanged(
        oldJob: MemoryMaintenanceJob?,
        newJob: MemoryMaintenanceJob,
        occurredAt: Long
    ) {
        runCatching {
            eventSink.onStatusChanged(
                MemoryMaintenanceStatusChangedEvent(
                    oldJob = oldJob,
                    newJob = newJob,
                    oldStatus = oldJob?.status,
                    newStatus = newJob.status,
                    occurredAt = occurredAt
                )
            )
        }
    }

    companion object {
        private const val MAX_ERROR_LENGTH = 500
        private const val DEFAULT_EXPIRED_LEASE_LIMIT = 100
        private const val DEFAULT_VISIBLE_LIMIT = 200
        private const val SEMANTIC_LEASE_SECONDS = 30 * 60L
        private const val INTERRUPTED_LEASE_GRACE_SECONDS = 15L
        private const val SEMANTIC_REQUEUE_DELAY_SECONDS = 120L
        private const val MAX_SEMANTIC_REQUEUE_CYCLES = 2
        private const val LOCAL_LEASE_SECONDS = 15 * 60L
        private val GENERATION_AWARE_TYPES = setOf(
            MemoryMaintenanceJobType.SYNC_VECTOR_INDEX,
            MemoryMaintenanceJobType.REBUILD_VECTOR_INDEX,
            MemoryMaintenanceJobType.RECONCILE_MEMORY_MUTATIONS
        )
        private val MANUALLY_RETRYABLE_STATUSES = setOf(
            MemoryMaintenanceJobStatus.FAILED_RETRYABLE,
            MemoryMaintenanceJobStatus.FAILED_TERMINAL,
            MemoryMaintenanceJobStatus.WAITING_REPAIR
        )
        private val RUNNABLE_JOB_STATUSES = setOf(
            MemoryMaintenanceJobStatus.PENDING,
            MemoryMaintenanceJobStatus.FAILED_RETRYABLE
        )
        private val SEMANTIC_RETRY_POLICY = MemoryMaintenanceRetryPolicy(
            maxAutomaticAttempts = 3,
            retryDelaysSeconds = listOf(30L, 120L),
            exhaustedStatus = MemoryMaintenanceJobStatus.FAILED_TERMINAL
        )
        private val LOCAL_RETRY_POLICY = MemoryMaintenanceRetryPolicy(
            maxAutomaticAttempts = 5,
            retryDelaysSeconds = listOf(30L, 120L, 600L, 3_600L),
            exhaustedStatus = MemoryMaintenanceJobStatus.WAITING_REPAIR
        )
    }
}

private data class MemoryMaintenanceRetryPolicy(
    val maxAutomaticAttempts: Int,
    val retryDelaysSeconds: List<Long>,
    val exhaustedStatus: String
) {
    fun delayAfterAttempt(attempts: Int): Long =
        retryDelaysSeconds.getOrElse((attempts - 1).coerceAtLeast(0)) { retryDelaysSeconds.last() }
}

class MemoryMaintenanceLeaseLostException(jobId: String) : IllegalStateException("Memory maintenance lease lost for job $jobId")

private const val REQUEUE_KEY_INFIX = ":requeue:"
private val REQUEUE_KEY_SUFFIXES = Regex("""(?::requeue:\d+)+$""")

private fun requeueKey(key: String, cycle: Int): String = "$key$REQUEUE_KEY_INFIX$cycle"

/**
 * The key of the batch a job descends from. An exhausted semantic batch is requeued as a new row
 * whose job ID and idempotency key gain a `:requeue:<cycle>` suffix, while the requeued row keeps
 * carrying the original frozen payload — and therefore the original batch identity.
 */
internal val MemoryMaintenanceJob.sourceIdempotencyKey: String
    get() = idempotencyKey.replace(REQUEUE_KEY_SUFFIXES, "")

enum class MemoryRecoveredJobDisposition {
    SUCCEEDED,
    ACTIVE,
    MISSING
}

object MemoryMaintenanceJobFamily {
    const val SEMANTIC = "semantic"
    const val INDEX = "index"
    const val REPAIR = "repair"

    val ALL = setOf(SEMANTIC, INDEX, REPAIR)

    fun forType(type: String): String = when (type) {
        MemoryMaintenanceJobType.REBUILD_MEMORY_INDEX,
        MemoryMaintenanceJobType.SYNC_VECTOR_INDEX,
        MemoryMaintenanceJobType.REBUILD_VECTOR_INDEX -> INDEX
        MemoryMaintenanceJobType.REPAIR_MARKDOWN_METADATA -> REPAIR
        MemoryMaintenanceJobType.RECONCILE_MEMORY_MUTATIONS -> REPAIR
        MemoryMaintenanceJobType.PLAN_DAILY_DISTILLATION -> REPAIR
        MemoryMaintenanceJobType.APPEND_DAILY_NOTE,
        MemoryMaintenanceJobType.DISTILL_DAILY_NOTES,
        MemoryMaintenanceJobType.PROMOTE_LONG_TERM_CANDIDATE,
        MemoryMaintenanceJobType.COMPACTION_FLUSH,
        MemoryMaintenanceJobType.CONSOLIDATE_TURN_BATCH,
        MemoryMaintenanceJobType.FOLD_CONTEXT_CHECKPOINT,
        MemoryMaintenanceJobType.CONSOLIDATE_LONG_TERM_MEMORY -> SEMANTIC
        else -> REPAIR
    }
}

object MemoryMaintenanceJobType {
    const val APPEND_DAILY_NOTE = "append_daily_note"
    const val REBUILD_MEMORY_INDEX = "rebuild_memory_index"
    const val SYNC_VECTOR_INDEX = "sync_vector_index"
    const val REBUILD_VECTOR_INDEX = "rebuild_vector_index"
    const val DISTILL_DAILY_NOTES = "distill_daily_notes"
    const val PROMOTE_LONG_TERM_CANDIDATE = "promote_long_term_candidate"
    const val REPAIR_MARKDOWN_METADATA = "repair_markdown_metadata"
    const val RECONCILE_MEMORY_MUTATIONS = "reconcile_memory_mutations"
    const val PLAN_DAILY_DISTILLATION = "plan_daily_distillation"
    const val COMPACTION_FLUSH = "compaction_flush"
    const val CONSOLIDATE_TURN_BATCH = "consolidate_turn_batch"
    const val CONSOLIDATE_LONG_TERM_MEMORY = "consolidate_long_term_memory"

    /**
     * Background context-checkpoint fold. **Not a memory job**, despite living in this registry.
     *
     * It borrows the `semantic` family for two concrete properties an LLM fold needs and the other
     * families do not offer: the `NetworkType.CONNECTED` work constraint and the long lease. It is
     * therefore dispatched *before* the memory-enabled gate in `MemoryMaintenanceProcessor`, because
     * context management is a separate feature and must keep working when long-term memory is off.
     *
     * Deliberately distinct from [COMPACTION_FLUSH], which despite the name is a memory job: it
     * flushes pending memory turns when the context is compacted. The two are unrelated.
     */
    const val FOLD_CONTEXT_CHECKPOINT = "fold_context_checkpoint"
}

object MemoryMaintenanceJobStatus {
    const val PENDING = "pending"
    const val RUNNING = "running"
    const val SUCCEEDED = "succeeded"
    const val FAILED_RETRYABLE = "failed_retryable"
    const val FAILED_TERMINAL = "failed_terminal"
    const val WAITING_REPAIR = "waiting_repair"
    const val BLOCKED_DEPENDENCY = "blocked_dependency"
    const val DISMISSED = "dismissed"
}

object MemoryMaintenanceJobRecoveryDisposition {
    const val REQUEUE_SCHEDULED = "requeue_scheduled"
    const val QUARANTINED = "quarantined"
}

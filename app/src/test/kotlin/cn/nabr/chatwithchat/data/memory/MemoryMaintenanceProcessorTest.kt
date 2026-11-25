package cn.nabr.chatwithchat.data.memory

import cn.nabr.chatwithchat.data.database.InMemoryMemoryRecoveryDao
import cn.nabr.chatwithchat.data.database.InMemoryMemoryTurnBatchDao
import cn.nabr.chatwithchat.data.database.entity.MemoryMaintenanceJob
import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.dto.Platform
import cn.nabr.chatwithchat.data.dto.ThemeSetting
import cn.nabr.chatwithchat.data.model.AvailableChatModel
import cn.nabr.chatwithchat.data.model.LastSelectedModel
import cn.nabr.chatwithchat.data.model.ModelRefreshResult
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.websearch.WebSearchBackend
import cn.nabr.chatwithchat.data.websearch.WebSearchMode
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryMaintenanceProcessorTest {

    @Test
    fun `interrupted semantic attempt schedules early lease recovery`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.DISTILL_DAILY_NOTES)))
        val scheduler = MemoryMaintenanceScheduler(jobDao, FIXED_CLOCK)
        var watchdogCalls = 0
        val processor = MemoryMaintenanceProcessor(
            maintenanceScheduler = scheduler,
            settingRepository = FakeMaintenanceSettingRepository(memoryEnabled = true),
            leaseWatchdog = object : MemoryMaintenanceLeaseWatchdog {
                override suspend fun scheduleLeaseWatchdog() {
                    watchdogCalls += 1
                    if (watchdogCalls == 1) throw CancellationException("worker stopped")
                }
            }
        )

        val failure = runCatching {
            processor.processRunnableJobs(MemoryMaintenanceJobFamily.SEMANTIC)
        }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertEquals(2, watchdogCalls)
        assertEquals(1_015L, jobDao.jobs.single().leaseExpiresAt)
        assertEquals(1, scheduler.resetExpiredRunningJobs(now = 1_015L))
        assertEquals(MEMORY_JOB_LEASE_EXPIRED, jobDao.jobs.single().lastError)
    }

    @Test
    fun `processor dismisses retired room index jobs without index access`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(
            listOf(
                job(MemoryMaintenanceJobType.REBUILD_MEMORY_INDEX),
                job(MemoryMaintenanceJobType.REPAIR_MARKDOWN_METADATA)
            )
        )
        val processor = createProcessor(jobDao = jobDao)

        val indexResult = processor.processRunnableJobs(MemoryMaintenanceJobFamily.INDEX)
        val repairResult = processor.processRunnableJobs(MemoryMaintenanceJobFamily.REPAIR)

        assertEquals(1, indexResult.terminalCount)
        assertEquals(1, repairResult.terminalCount)
        assertTrue(jobDao.jobs.all { it.status == MemoryMaintenanceJobStatus.DISMISSED })
        assertTrue(jobDao.jobs.all { it.lastError == MemoryMaintenanceProcessor.LEGACY_ROOM_INDEX_DISMISS_REASON })
    }

    @Test
    fun `vector index sync success marks job succeeded`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.SYNC_VECTOR_INDEX)))
        val processor = createProcessor(
            jobDao = jobDao,
            memoryIndexSyncService = syncServiceReturning(MemoryIndexSyncResult.Succeeded)
        )

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.INDEX)

        assertEquals(1, result.succeededCount)
        assertEquals(MemoryMaintenanceJobStatus.SUCCEEDED, jobDao.jobs.single().status)
    }

    @Test
    fun `superseded vector index sync marks job succeeded`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.SYNC_VECTOR_INDEX)))
        val processor = createProcessor(
            jobDao = jobDao,
            memoryIndexSyncService = syncServiceReturning(MemoryIndexSyncResult.Superseded)
        )

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.INDEX)

        assertEquals(1, result.succeededCount)
        assertEquals(MemoryMaintenanceJobStatus.SUCCEEDED, jobDao.jobs.single().status)
    }

    @Test
    fun `retryable vector index sync marks job retryable`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.SYNC_VECTOR_INDEX)))
        val processor = createProcessor(
            jobDao = jobDao,
            memoryIndexSyncService = syncServiceReturning(MemoryIndexSyncResult.Retryable("embedding_provider_loading"))
        )

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.INDEX)

        assertEquals(1, result.retryableCount)
        assertEquals(MemoryMaintenanceJobStatus.FAILED_RETRYABLE, jobDao.jobs.single().status)
        assertEquals("embedding_provider_loading", jobDao.jobs.single().lastError)
    }

    @Test
    fun `unexpected failure after model binding persists against the latest row version`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.SYNC_VECTOR_INDEX)))
        val scheduler = MemoryMaintenanceScheduler(jobDao, FIXED_CLOCK)
        val processor = MemoryMaintenanceProcessor(
            maintenanceScheduler = scheduler,
            settingRepository = FakeMaintenanceSettingRepository(memoryEnabled = true),
            leaseWatchdog = NoOpLeaseWatchdog,
            memoryIndexSyncService = MemoryIndexSyncService { claimed ->
                scheduler.bindResolvedModel(
                    job = claimed,
                    platformUid = "platform-1",
                    modelId = "model-1"
                )
                error("failure_after_model_binding")
            }
        )

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.INDEX)

        val failed = jobDao.jobs.single()
        assertEquals(1, result.retryableCount)
        assertEquals(MemoryMaintenanceJobStatus.FAILED_RETRYABLE, failed.status)
        assertEquals("failure_after_model_binding", failed.lastError)
        assertEquals("platform-1", failed.resolvedPlatformUid)
        assertEquals("model-1", failed.resolvedModelId)
        assertEquals(3L, failed.rowVersion)
    }

    @Test
    fun `blocked vector index sync marks dependency blocked`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.SYNC_VECTOR_INDEX)))
        val processor = createProcessor(
            jobDao = jobDao,
            memoryIndexSyncService = syncServiceReturning(MemoryIndexSyncResult.BlockedDependency("artifact_missing"))
        )

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.INDEX)

        assertEquals(1, result.blockedCount)
        assertEquals(MemoryMaintenanceJobStatus.BLOCKED_DEPENDENCY, jobDao.jobs.single().status)
        assertEquals("artifact_missing", jobDao.jobs.single().blockedReason)
    }

    @Test
    fun `terminal vector index sync marks job terminal`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.SYNC_VECTOR_INDEX)))
        val processor = createProcessor(
            jobDao = jobDao,
            memoryIndexSyncService = syncServiceReturning(MemoryIndexSyncResult.Terminal("vector_manifest_conflict"))
        )

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.INDEX)

        assertEquals(1, result.terminalCount)
        assertEquals(MemoryMaintenanceJobStatus.FAILED_TERMINAL, jobDao.jobs.single().status)
        assertEquals("vector_manifest_conflict", jobDao.jobs.single().lastError)
    }

    @Test
    fun `missing vector index sync service blocks job explicitly`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.SYNC_VECTOR_INDEX)))
        val processor = createProcessor(jobDao = jobDao)

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.INDEX)

        assertEquals(1, result.blockedCount)
        assertEquals(MemoryMaintenanceJobStatus.BLOCKED_DEPENDENCY, jobDao.jobs.single().status)
        assertEquals("vector_index_synchronizer_not_available", jobDao.jobs.single().blockedReason)
    }

    @Test
    fun `processor retries distillation when its service is unavailable`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.DISTILL_DAILY_NOTES)))
        val processor = createProcessor(jobDao = jobDao)

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.SEMANTIC)

        assertEquals(1, result.retryableCount)
        assertEquals(MemoryMaintenanceJobStatus.FAILED_RETRYABLE, jobDao.jobs.single().status)
        assertEquals(
            "daily_distillation_not_available",
            jobDao.jobs.single().lastError
        )
    }

    @Test
    fun `batch consolidation requeues after three automatic attempts`() = runBlocking {
        val initialJob = job(MemoryMaintenanceJobType.CONSOLIDATE_TURN_BATCH)
        val jobDao = InMemoryMaintenanceJobDao(listOf(initialJob))
        val processor = createProcessor(jobDao = jobDao)

        repeat(3) {
            processor.processRunnableJobs(MemoryMaintenanceJobFamily.SEMANTIC)
            val currentJob = jobDao.getById(initialJob.jobId)!!
            if (currentJob.status == MemoryMaintenanceJobStatus.FAILED_RETRYABLE) {
                jobDao.forceUpdate(currentJob.copy(nextRunAt = 1_000L))
            }
        }

        val sourceJob = jobDao.getById(initialJob.jobId)!!
        val requeuedJob = jobDao.jobs.single { it.jobId != initialJob.jobId }
        assertEquals(3, sourceJob.attempts)
        assertEquals(MemoryMaintenanceJobStatus.WAITING_REPAIR, sourceJob.status)
        assertEquals("batch_consolidation_pending", sourceJob.lastError)
        assertEquals(MemoryMaintenanceJobRecoveryDisposition.REQUEUE_SCHEDULED, sourceJob.recoveryDisposition)
        assertEquals(MemoryMaintenanceJobStatus.PENDING, requeuedJob.status)
        assertEquals(1, requeuedJob.requeueCycle)
    }

    @Test
    fun `memory disabled dismisses batch without retrying`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.CONSOLIDATE_TURN_BATCH)))
        val processor = createProcessor(jobDao = jobDao, memoryEnabled = false)

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.SEMANTIC)

        assertEquals(1, result.terminalCount)
        assertEquals(MemoryMaintenanceJobStatus.DISMISSED, jobDao.jobs.single().status)
        assertTrue(jobDao.jobs.single().attempts > 0)
        assertEquals(0, processor.processRunnableJobs(MemoryMaintenanceJobFamily.SEMANTIC).processedCount)
    }

    @Test
    fun `memory disabled dismisses daily planning without a retry loop`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.PLAN_DAILY_DISTILLATION)))
        val processor = createProcessor(jobDao = jobDao, memoryEnabled = false)

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.REPAIR)

        assertEquals(1, result.terminalCount)
        assertEquals(MemoryMaintenanceJobStatus.DISMISSED, jobDao.jobs.single().status)
        assertEquals("memory_disabled", jobDao.jobs.single().lastError)
        assertEquals(0, processor.processRunnableJobs(MemoryMaintenanceJobFamily.REPAIR).processedCount)
    }

    @Test
    fun `claim schedules the required lease watchdog`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(listOf(job(MemoryMaintenanceJobType.PROMOTE_LONG_TERM_CANDIDATE)))
        val watchdog = RecordingLeaseWatchdog()
        val processor = createProcessor(jobDao = jobDao, leaseWatchdog = watchdog)

        processor.processRunnableJobs(MemoryMaintenanceJobFamily.SEMANTIC)

        assertEquals(1, watchdog.scheduleCount)
    }

    @Test
    fun `processor completes persisted mutation reconciliation jobs`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(
            listOf(job(MemoryMaintenanceJobType.RECONCILE_MEMORY_MUTATIONS))
        )
        val scheduler = MemoryMaintenanceScheduler(jobDao, FIXED_CLOCK)
        val fileStore = MemoryFileStore(
            MemoryFilePaths(Files.createTempDirectory("memory-mutation-repair-processor").toFile()),
            FIXED_CLOCK
        )
        fileStore.ensureStore().getOrThrow()
        val coordinator = MemoryMutationCoordinator(
            recoveryDao = InMemoryMemoryRecoveryDao(),
            memoryFileStore = fileStore,
            maintenanceScheduler = scheduler,
            workEnqueuer = RecordingWorkEnqueuer(),
            clock = FIXED_CLOCK
        )
        val recoveryService = MemoryMutationRecoveryService(
            memoryMutationCoordinator = coordinator,
            turnBatchDao = InMemoryMemoryTurnBatchDao(),
            maintenanceScheduler = scheduler,
            clock = FIXED_CLOCK
        )
        val processor = createProcessor(
            jobDao = jobDao,
            memoryMutationRecoveryService = recoveryService
        )

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.REPAIR)

        assertEquals(1, result.succeededCount)
        assertEquals(MemoryMaintenanceJobStatus.SUCCEEDED, jobDao.jobs.single().status)
    }

    @Test
    fun `processor defers active source recovery to lease watchdog without retry churn`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(
            listOf(job(MemoryMaintenanceJobType.RECONCILE_MEMORY_MUTATIONS))
        )
        val scheduler = MemoryMaintenanceScheduler(jobDao, FIXED_CLOCK)
        val sourceJob = scheduler.enqueue(
            type = MemoryMaintenanceJobType.CONSOLIDATE_TURN_BATCH,
            idempotencyKey = "active-recovery-source",
            payloadJson = "{}",
            jobId = "active-recovery-source"
        )
        val claimedSourceJob = checkNotNull(
            scheduler.claimNextRunnable(
                family = MemoryMaintenanceJobFamily.SEMANTIC,
                leaseOwner = "active-recovery-owner"
            )
        )
        val recoveryDao = InMemoryMemoryRecoveryDao()
        val fileStore = MemoryFileStore(
            MemoryFilePaths(Files.createTempDirectory("memory-active-repair-processor").toFile()),
            FIXED_CLOCK
        )
        fileStore.ensureStore().getOrThrow()
        val coordinator = MemoryMutationCoordinator(
            recoveryDao = recoveryDao,
            memoryFileStore = fileStore,
            maintenanceScheduler = scheduler,
            workEnqueuer = RecordingWorkEnqueuer(),
            clock = FIXED_CLOCK
        )
        val prepared = coordinator.prepare(
            semanticJobId = sourceJob.jobId,
            semanticBatchId = "active-recovery-batch",
            targets = emptyList()
        )
        val recoveryService = MemoryMutationRecoveryService(
            memoryMutationCoordinator = coordinator,
            turnBatchDao = InMemoryMemoryTurnBatchDao(),
            maintenanceScheduler = scheduler,
            clock = FIXED_CLOCK
        )
        val watchdog = RecordingLeaseWatchdog()
        val processor = createProcessor(
            jobDao = jobDao,
            leaseWatchdog = watchdog,
            memoryMutationRecoveryService = recoveryService
        )

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.REPAIR)

        assertEquals(1, result.processedCount)
        assertEquals(0, result.succeededCount)
        assertEquals(0, result.retryableCount)
        assertEquals(1, result.deferredCount)
        assertEquals(2, watchdog.scheduleCount)
        assertEquals(claimedSourceJob, jobDao.getById(sourceJob.jobId))
        assertEquals(
            MemoryMaintenanceJobStatus.SUCCEEDED,
            jobDao.jobs.single { maintenanceJob ->
                maintenanceJob.type == MemoryMaintenanceJobType.RECONCILE_MEMORY_MUTATIONS
            }.status
        )
        assertEquals(
            MemoryMutationState.SEMANTIC_ACK_PENDING,
            checkNotNull(recoveryDao.getMutationGroup(prepared.group.groupId)).state
        )
    }

    @Test
    fun `reconcile processor finalizes newly expired source and bootstraps without failure events`() = runBlocking {
        val clock = MutableMaintenanceProcessorClock(1_000L)
        val jobDao = InMemoryMaintenanceJobDao(
            listOf(job(MemoryMaintenanceJobType.RECONCILE_MEMORY_MUTATIONS))
        )
        val statusEvents = mutableListOf<MemoryMaintenanceStatusChangedEvent>()
        val scheduler = MemoryMaintenanceScheduler(
            jobDao = jobDao,
            clock = clock,
            eventSink = object : MemoryMaintenanceEventSink {
                override suspend fun onStatusChanged(event: MemoryMaintenanceStatusChangedEvent) {
                    statusEvents += event
                }
            }
        )
        val sourceJob = scheduler.enqueue(
            type = MemoryMaintenanceJobType.CONSOLIDATE_TURN_BATCH,
            idempotencyKey = "processor-expiring-source",
            payloadJson = "{}",
            jobId = "processor-expiring-source"
        )
        val claimedSourceJob = checkNotNull(
            scheduler.claimNextRunnable(
                family = MemoryMaintenanceJobFamily.SEMANTIC,
                leaseOwner = "processor-expiring-owner"
            )
        )
        val recoveryDao = InMemoryMemoryRecoveryDao()
        val fileStore = MemoryFileStore(
            MemoryFilePaths(Files.createTempDirectory("memory-expired-repair-bootstrap").toFile()),
            clock
        )
        fileStore.ensureStore().getOrThrow()
        val workEnqueuer = RecordingWorkEnqueuer()
        val coordinator = MemoryMutationCoordinator(
            recoveryDao = recoveryDao,
            memoryFileStore = fileStore,
            maintenanceScheduler = scheduler,
            workEnqueuer = workEnqueuer,
            clock = clock
        )
        coordinator.prepare(
            semanticJobId = sourceJob.jobId,
            semanticBatchId = "processor-expiring-batch",
            targets = emptyList()
        )
        val recoveryService = MemoryMutationRecoveryService(
            memoryMutationCoordinator = coordinator,
            turnBatchDao = InMemoryMemoryTurnBatchDao(),
            maintenanceScheduler = scheduler,
            clock = clock
        )
        val bootstrapService = MemoryVectorIndexBootstrapService(
            recoveryDao = recoveryDao,
            memoryFileStore = fileStore,
            mutationCoordinator = coordinator
        )
        val repairer = MemoryMaintenanceRepairer(
            maintenanceScheduler = scheduler,
            workScheduler = workEnqueuer,
            memoryMutationRecoveryService = recoveryService,
            memoryVectorIndexBootstrapService = bootstrapService
        )

        repairer.repairAndEnqueue()

        assertEquals(MemoryMaintenanceJobStatus.RUNNING, jobDao.getById(sourceJob.jobId)?.status)
        assertEquals(null, recoveryDao.getCorpusState("chat_recall_long_term"))

        clock.setEpochSecond(checkNotNull(claimedSourceJob.leaseExpiresAt) + 1L)
        val processor = MemoryMaintenanceProcessor(
            maintenanceScheduler = scheduler,
            settingRepository = FakeMaintenanceSettingRepository(memoryEnabled = true),
            leaseWatchdog = RecordingLeaseWatchdog(),
            memoryMutationRecoveryService = recoveryService,
            memoryVectorIndexBootstrapService = bootstrapService
        )

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.REPAIR)

        assertEquals(
            "result=$result source=${jobDao.getById(sourceJob.jobId)} repair=${jobDao.getById("job_${MemoryMaintenanceJobType.RECONCILE_MEMORY_MUTATIONS}")} events=$statusEvents",
            1,
            result.succeededCount
        )
        assertEquals(MemoryMaintenanceJobStatus.SUCCEEDED, jobDao.getById(sourceJob.jobId)?.status)
        assertTrue(recoveryDao.getCorpusState("chat_recall_long_term") != null)
        assertTrue(
            statusEvents.none { event ->
                event.newStatus in setOf(
                    MemoryMaintenanceJobStatus.FAILED_RETRYABLE,
                    MemoryMaintenanceJobStatus.FAILED_TERMINAL,
                    MemoryMaintenanceJobStatus.WAITING_REPAIR
                )
            }
        )
    }

    @Test
    fun `processor materializes a due daily distillation plan`() = runBlocking {
        val fileStore = MemoryFileStore(
            MemoryFilePaths(Files.createTempDirectory("memory-daily-plan-processor").toFile()),
            FIXED_CLOCK
        )
        fileStore.ensureStore().getOrThrow()
        fileStore.appendDailyNote(
            MarkdownMemoryCodec().renderDailyAppend(
                listOf(
                    MarkdownMemoryEntry(
                        id = "daily-stable",
                        text = "Stable preference.",
                        type = "communication_style",
                        sensitivity = MemorySensitivity.NORMAL,
                        source = MemorySource.EXPLICIT_USER_STATEMENT
                    )
                )
            ),
            LocalDate.of(1969, 12, 31)
        ).getOrThrow()
        val jobDao = InMemoryMaintenanceJobDao()
        val recoveryDao = InMemoryMemoryRecoveryDao()
        val enqueuer = RecordingWorkEnqueuer()
        val activityDao = InMemoryActivityLogDao()
        val activityLogger = RoomMemoryActivityLogger(activityDao, FIXED_CLOCK)
        val dailyScheduler = MemoryDailyDistillationScheduler(
            memoryFileStore = fileStore,
            markdownMemoryCodec = MarkdownMemoryCodec(),
            recoveryDao = recoveryDao,
            maintenanceScheduler = MemoryMaintenanceScheduler(jobDao, FIXED_CLOCK),
            settingRepository = FakeMaintenanceSettingRepository(memoryEnabled = true),
            workEnqueuer = enqueuer,
            activityLogger = activityLogger,
            clock = FIXED_CLOCK
        )
        dailyScheduler.ensurePlanningJobs()
        val processor = createProcessor(
            jobDao = jobDao,
            memoryDailyDistillationScheduler = dailyScheduler,
            activityLogger = activityLogger
        )

        val result = processor.processRunnableJobs(MemoryMaintenanceJobFamily.REPAIR, limit = 1)

        assertEquals(1, result.succeededCount)
        assertEquals(1, jobDao.jobs.count { job -> job.type == MemoryMaintenanceJobType.DISTILL_DAILY_NOTES })
        assertEquals(1, recoveryDao.getDistillationCheckpointsByStatuses(listOf(MemoryDistillationCheckpointStatus.PENDING)).size)
        val processedPlan = jobDao.jobs.single { job ->
            job.type == MemoryMaintenanceJobType.PLAN_DAILY_DISTILLATION && job.nextRunAt == null
        }
        val plannerRow = activityDao.rows.single { row -> row.jobId == processedPlan.jobId }
        assertEquals(MemoryActivityCategory.MAINTENANCE_PLANNING, plannerRow.category)
        assertEquals(MemoryActivityPhase.PLANNING, plannerRow.phase)
        assertEquals(MemoryActivityStatus.SUCCEEDED, plannerRow.status)
        assertEquals(MemoryDailyDistillationPlanReason.SEMANTIC_JOB_SCHEDULED, plannerRow.errorCode)
        assertEquals(null, plannerRow.platformUid)
        assertEquals(null, plannerRow.modelId)
        assertEquals(1, activityDao.rows.count { row -> row.jobId == processedPlan.jobId })
    }

    @Test
    fun `repairer resets stale running jobs and enqueues work`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(
            listOf(
                job(
                    type = MemoryMaintenanceJobType.REBUILD_MEMORY_INDEX,
                    status = MemoryMaintenanceJobStatus.RUNNING,
                    updatedAt = 1L
                )
            )
        )
        val enqueuer = RecordingWorkEnqueuer()
        val repairer = MemoryMaintenanceRepairer(
            maintenanceScheduler = MemoryMaintenanceScheduler(jobDao, FIXED_CLOCK),
            workScheduler = enqueuer
        )

        val result = repairer.repairAndEnqueue()

        assertEquals(1, result.resetCount)
        assertTrue(result.schedulingSucceeded)
        assertEquals(
            listOf(EnqueuedMemoryWork(MemoryMaintenanceJobFamily.INDEX, 0L)),
            enqueuer.works
        )
        assertEquals(MemoryMaintenanceJobStatus.FAILED_RETRYABLE, jobDao.jobs.single().status)
    }

    @Test
    fun `repair scheduling failure keeps persisted retry truth without throwing`() = runBlocking {
        val activityDao = InMemoryActivityLogDao()
        val jobDao = InMemoryMaintenanceJobDao(
            listOf(
                job(
                    type = MemoryMaintenanceJobType.REBUILD_MEMORY_INDEX,
                    status = MemoryMaintenanceJobStatus.RUNNING,
                    updatedAt = 1L
                )
            )
        )
        val repairer = MemoryMaintenanceRepairer(
            maintenanceScheduler = MemoryMaintenanceScheduler(jobDao, FIXED_CLOCK),
            workScheduler = FailingRepairWorkEnqueuer,
            activityLogger = RoomMemoryActivityLogger(activityDao, FIXED_CLOCK)
        )

        val result = repairer.repairAndEnqueue()

        assertEquals(1, result.resetCount)
        assertFalse(result.schedulingSucceeded)
        assertEquals(MemoryMaintenanceJobStatus.FAILED_RETRYABLE, jobDao.jobs.single().status)
        assertEquals(1_000L, jobDao.jobs.single().nextRunAt)
        assertTrue(activityDao.rows.isNotEmpty())
        assertTrue(activityDao.rows.all { row -> row.status == MemoryActivityStatus.FAILED })
        assertTrue(activityDao.rows.all { row -> row.errorCode?.startsWith("repair_") == true })
        assertTrue(activityDao.rows.none { row -> row.phaseSummaryJson.orEmpty().contains("work scheduling unavailable") })
    }

    @Test
    fun `repairer also enqueues earliest future retry`() = runBlocking {
        val jobDao = InMemoryMaintenanceJobDao(
            listOf(
                job(
                    type = MemoryMaintenanceJobType.APPEND_DAILY_NOTE,
                    status = MemoryMaintenanceJobStatus.FAILED_RETRYABLE,
                    updatedAt = 1L,
                    nextRunAt = 1_120L
                )
            )
        )
        val enqueuer = RecordingWorkEnqueuer()
        val repairer = MemoryMaintenanceRepairer(
            maintenanceScheduler = MemoryMaintenanceScheduler(jobDao, FIXED_CLOCK),
            workScheduler = enqueuer
        )

        repairer.repairAndEnqueue()

        assertEquals(
            listOf(EnqueuedMemoryWork(MemoryMaintenanceJobFamily.SEMANTIC, 120L)),
            enqueuer.works
        )
    }

    private fun job(
        type: String,
        status: String = MemoryMaintenanceJobStatus.PENDING,
        updatedAt: Long = 10L,
        payloadJson: String = "{}",
        nextRunAt: Long? = null
    ): MemoryMaintenanceJob = MemoryMaintenanceJob(
        jobId = "job_$type",
        type = type,
        status = status,
        idempotencyKey = "key_$type",
        payloadJson = payloadJson,
        attempts = 0,
        lastError = null,
        createdAt = 1L,
        startedAt = null,
        updatedAt = updatedAt,
        nextRunAt = nextRunAt,
        family = MemoryMaintenanceJobFamily.forType(type)
    )

    private fun createProcessor(
        jobDao: InMemoryMaintenanceJobDao,
        memoryEnabled: Boolean = true,
        leaseWatchdog: MemoryMaintenanceLeaseWatchdog = NoOpLeaseWatchdog,
        memoryMutationRecoveryService: MemoryMutationRecoveryService? = null,
        memoryIndexSyncService: MemoryIndexSyncService? = null,
        memoryDailyDistillationScheduler: MemoryDailyDistillationScheduler? = null,
        activityLogger: MemoryActivityLogger = MemoryActivityLogger.None
    ): MemoryMaintenanceProcessor = MemoryMaintenanceProcessor(
        maintenanceScheduler = MemoryMaintenanceScheduler(jobDao, FIXED_CLOCK),
        settingRepository = FakeMaintenanceSettingRepository(memoryEnabled = memoryEnabled),
        leaseWatchdog = leaseWatchdog,
        memoryMutationRecoveryService = memoryMutationRecoveryService,
        memoryIndexSyncService = memoryIndexSyncService,
        memoryDailyDistillationScheduler = memoryDailyDistillationScheduler,
        activityLogger = activityLogger
    )

    private fun syncServiceReturning(result: MemoryIndexSyncResult): MemoryIndexSyncService =
        MemoryIndexSyncService { result }

    private companion object {
        val FIXED_CLOCK: Clock = Clock.fixed(Instant.ofEpochSecond(1_000L), ZoneOffset.UTC)
    }
}

private data object NoOpLeaseWatchdog : MemoryMaintenanceLeaseWatchdog {
    override suspend fun scheduleLeaseWatchdog() = Unit
}

private class RecordingLeaseWatchdog : MemoryMaintenanceLeaseWatchdog {
    var scheduleCount = 0

    override suspend fun scheduleLeaseWatchdog() {
        scheduleCount += 1
    }
}

private class MutableMaintenanceProcessorClock(epochSecond: Long) : Clock() {
    private var currentInstant = Instant.ofEpochSecond(epochSecond)

    fun setEpochSecond(epochSecond: Long) {
        currentInstant = Instant.ofEpochSecond(epochSecond)
    }

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = Clock.fixed(currentInstant, zone)

    override fun instant(): Instant = currentInstant
}

private data object FailingRepairWorkEnqueuer : MemoryMaintenanceWorkEnqueuer {
    override fun enqueueWork(family: String, delaySeconds: Long) {
        error("work scheduling unavailable")
    }
}

internal class FakeMaintenanceSettingRepository(
    var memoryEnabled: Boolean,
    private val platforms: List<PlatformV2> = emptyList(),
    private val platformModels: List<PlatformModelV2> = platforms.map { platform ->
        PlatformModelV2(
            platformUid = platform.uid,
            modelId = platform.model,
            displayName = platform.model,
            enabled = true
        )
    }
) : SettingRepository {
    override suspend fun fetchMemoryEnabled(): Boolean = memoryEnabled
    override suspend fun fetchMemoryModelPreference(): MemoryModelPreference = MemoryModelPreference.Auto
    override suspend fun fetchPlatforms(): List<Platform> = emptyList()
    override suspend fun fetchPlatformV2s(): List<PlatformV2> = platforms
    override suspend fun fetchPlatformModels(): List<PlatformModelV2> = platformModels
    override suspend fun fetchPlatformModels(platformUid: String): List<PlatformModelV2> =
        platformModels.filter { model -> model.platformUid == platformUid }
    override suspend fun fetchEnabledChatModels(): List<AvailableChatModel> = emptyList()
    override suspend fun resolveDefaultChatModel(): AvailableChatModel? = null
    override suspend fun fetchThemes(): ThemeSetting = ThemeSetting()
    override suspend fun fetchLastSelectedModel(): LastSelectedModel? = null
    override suspend fun fetchMemoryMaintenanceNotificationsEnabled(): Boolean = true
    override suspend fun fetchToolCallingMode(): ToolCallingMode = ToolCallingMode.Off
    override suspend fun fetchDisabledToolNames(): Set<String> = emptySet()
    override suspend fun fetchWebSearchMode(): WebSearchMode = WebSearchMode.Off
    override suspend fun fetchWebSearchBackend(): WebSearchBackend = WebSearchBackend.Searxng
    override suspend fun fetchWebSearchSearxngBaseUrl(): String = ""
    override suspend fun fetchWebSearchAnySearchApiKey(): String = ""
    override suspend fun migrateToPlatformV2() = Unit
    override suspend fun updatePlatforms(platforms: List<Platform>) = Unit
    override suspend fun updateThemes(themeSetting: ThemeSetting) = Unit
    override suspend fun updateLastSelectedModel(platformUid: String, model: String, reasoningMode: ReasoningMode) = Unit
    override suspend fun updateMemoryEnabled(enabled: Boolean) = Unit
    override suspend fun updateMemoryModelPreference(preference: MemoryModelPreference) = Unit
    override suspend fun updateMemoryMaintenanceNotificationsEnabled(enabled: Boolean) = Unit
    override suspend fun updateToolCallingMode(mode: ToolCallingMode) = Unit
    override suspend fun updateMcpAllowLowRiskOperations(enabled: Boolean) = Unit
    override suspend fun updateToolEnabled(toolName: String, enabled: Boolean) = Unit
    override suspend fun updateWebSearchMode(mode: WebSearchMode) = Unit
    override suspend fun updateWebSearchBackend(backend: WebSearchBackend) = Unit
    override suspend fun updateWebSearchSearxngBaseUrl(baseUrl: String) = Unit
    override suspend fun updateWebSearchAnySearchApiKey(apiKey: String) = Unit
    override suspend fun refreshPlatformModels(platformUid: String): ModelRefreshResult = error("Not used")
    override suspend fun updatePlatformModelEnabled(platformUid: String, modelId: String, enabled: Boolean) = Unit
    override suspend fun setPlatformDefaultModel(platformUid: String, modelId: String) = Unit
    override suspend fun addPlatformV2(platform: PlatformV2) = Unit
    override suspend fun updatePlatformV2(platform: PlatformV2) = Unit
    override suspend fun deletePlatformV2(platform: PlatformV2) = Unit
    override suspend fun getPlatformV2ById(id: Int): PlatformV2? = null
}

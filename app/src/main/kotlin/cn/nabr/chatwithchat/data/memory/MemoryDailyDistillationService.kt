package cn.nabr.chatwithchat.data.memory

import cn.nabr.chatwithchat.BuildConfig
import cn.nabr.chatwithchat.data.database.dao.MemoryDailyEvidenceDecisionUpdate
import cn.nabr.chatwithchat.data.database.dao.MemoryRecoveryDao
import cn.nabr.chatwithchat.data.database.entity.MemoryDailyEvidenceDecision
import cn.nabr.chatwithchat.data.database.entity.MemoryDistillationCheckpoint
import cn.nabr.chatwithchat.data.database.entity.MemoryMaintenanceJob
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.repository.SettingRepository
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class MemoryDailyDistillationService(
    private val recoveryDao: MemoryRecoveryDao,
    private val maintenanceScheduler: MemoryMaintenanceScheduler,
    private val settingRepository: SettingRepository,
    private val modelResolver: MemoryModelResolver,
    private val memoryIntelligence: MemoryIntelligence,
    private val memoryFileStore: MemoryFileStore,
    private val operationController: MemoryDailyDistillationOperationController,
    private val memoryMutationCoordinator: MemoryMutationCoordinator,
    private val dailyDistillationScheduler: MemoryDailyDistillationScheduler,
    private val failureResponseStore: MemoryMaintenanceFailureResponseStore = MemoryMaintenanceFailureResponseStore.None,
    private val activityLogger: MemoryActivityLogger = MemoryActivityLogger.None,
    private val commitObserver: MemoryDailyDistillationCommitObserver = MemoryDailyDistillationCommitObserver.None,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val json: Json = Json {
        ignoreUnknownKeys = false
        isLenient = false
        encodeDefaults = true
        explicitNulls = false
    }
) : MemoryDailyDistillationRecoveryFinalizer {
    suspend fun process(job: MemoryMaintenanceJob): MemoryDailyDistillationProcessResult {
        terminalResultOrNull(job)?.let { return it }
        val payload = decodePayload(job) ?: run {
            val activityRunId = activityLogger.startSemanticRun(job, MemoryActivityCategory.DAILY_DISTILLATION)
            activityLogger.finishRunSafely(
                activityRunId,
                MemoryActivityStatus.FAILED,
                MemoryActivityRunData(errorCode = "invalid_daily_distillation_payload"),
                expectedPhase = MemoryActivityPhase.MODEL_RESOLUTION
            )
            return terminal(job, "invalid_daily_distillation_payload")
        }
        val inputCount = payload.input.dailyEvidence.size
        val activityRunId = activityLogger.startSemanticRun(
            job = job,
            category = MemoryActivityCategory.DAILY_DISTILLATION,
            triggerReason = "daily_batch",
            inputCount = inputCount
        )
        var checkpoint = checkpointFor(job, payload) ?: run {
            activityLogger.finishRunSafely(
                activityRunId,
                MemoryActivityStatus.FAILED,
                MemoryActivityRunData(inputCount = inputCount, errorCode = "daily_checkpoint_missing"),
                expectedPhase = MemoryActivityPhase.MODEL_RESOLUTION
            )
            return terminal(job, "daily_distillation_checkpoint_missing")
        }
        if (checkpoint.status == MemoryDistillationCheckpointStatus.COMPLETED) {
            maintenanceScheduler.markSucceeded(job)
            val mutation = checkNotNull(memoryMutationCoordinator.findBySemanticJobId(job.jobId)) {
                "Completed daily distillation checkpoint is missing its mutation"
            }
            check(mutation.group.groupId == checkpoint.mutationGroupId) {
                "Completed daily distillation checkpoint has a mismatched mutation"
            }
            recoveryDao.finalizeDailyEvidenceDecisions(
                checkpointId = checkpoint.checkpointId,
                mutationGroupId = mutation.group.groupId,
                pendingState = MemoryDailyEvidenceDecision.PENDING,
                finalDecisions = MemoryDailyEvidenceDecision.FINAL.toList(),
                decidedAt = now()
            )
            memoryMutationCoordinator.acknowledgeSemanticCompletion(mutation.group.groupId)
            dailyDistillationScheduler.ensurePlanningJobs()
            activityLogger.finishRunSafely(
                activityRunId,
                MemoryActivityStatus.NO_OP,
                MemoryActivityRunData(inputCount = inputCount),
                expectedPhase = MemoryActivityPhase.MODEL_RESOLUTION
            )
            return MemoryDailyDistillationProcessResult(
                status = MemoryDailyDistillationProcessResult.STATUS_DUPLICATE,
                jobId = job.jobId
            )
        }
        if (!settingRepository.fetchMemoryEnabled()) {
            maintenanceScheduler.markDismissed(job, "memory_disabled")
            activityLogger.finishRunSafely(
                activityRunId,
                MemoryActivityStatus.SKIPPED,
                MemoryActivityRunData(inputCount = inputCount, errorCode = "memory_disabled"),
                expectedPhase = MemoryActivityPhase.MODEL_RESOLUTION
            )
            return MemoryDailyDistillationProcessResult(
                status = MemoryDailyDistillationProcessResult.STATUS_TERMINAL,
                jobId = job.jobId,
                reason = "memory_disabled"
            )
        }
        check(job.status == MemoryMaintenanceJobStatus.RUNNING) { "memory_job_not_claimed" }
        check(!job.leaseOwner.isNullOrBlank()) { "memory_job_missing_lease" }

        var runningJob = job
        var mutation = memoryMutationCoordinator.findBySemanticJobId(job.jobId)
        val resumedMutation = mutation != null
        var operationCount = 0
        var operationDiagnostics = emptyList<MemoryOperationDiagnostic>()
        var activityPlatform: PlatformV2? = null
        var rawResponseJson: String? = null
        if (mutation == null) {
            val sourceState = validateFrozenSources(payload.input)
            if (sourceState != null) {
                checkpoint = transitionCheckpoint(
                    checkpoint = checkpoint,
                    newStatus = sourceState,
                    newTargetSourceHash = checkpoint.targetSourceHash,
                    mutationGroupId = null,
                    processedAt = null
                )
                maintenanceScheduler.markDismissed(job, sourceState)
                dailyDistillationScheduler.ensurePlanningJobs()
                activityLogger.finishRunSafely(
                    activityRunId,
                    MemoryActivityStatus.SKIPPED,
                    MemoryActivityRunData(inputCount = inputCount, errorCode = "daily_source_stale"),
                    expectedPhase = MemoryActivityPhase.MODEL_RESOLUTION
                )
                return MemoryDailyDistillationProcessResult(
                    status = MemoryDailyDistillationProcessResult.STATUS_TERMINAL,
                    jobId = job.jobId,
                    reason = sourceState
                )
            }

            runningJob = maintenanceScheduler.renewClaimedLease(runningJob)
            val binding = resolveClaimedMemoryModel(
                job = runningJob,
                settingRepository = settingRepository,
                modelResolver = modelResolver,
                maintenanceScheduler = maintenanceScheduler
            )
            val resolvedPlatform = when (binding) {
                is ClaimedMemoryModelBinding.Unavailable -> {
                    val reason = binding.reason.code
                    activityLogger.finishRunSafely(
                        activityRunId,
                        MemoryActivityStatus.BLOCKED,
                        MemoryActivityRunData(inputCount = inputCount, errorCode = reason),
                        expectedPhase = MemoryActivityPhase.MODEL_RESOLUTION
                    )
                    maintenanceScheduler.markBlockedDependency(runningJob, reason)
                    dailyDistillationScheduler.ensurePlanningJobs()
                    return MemoryDailyDistillationProcessResult(
                        status = MemoryDailyDistillationProcessResult.STATUS_BLOCKED,
                        jobId = runningJob.jobId,
                        reason = reason
                    )
                }
                is ClaimedMemoryModelBinding.Resolved -> {
                    runningJob = binding.job
                    binding.platform
                }
            }
            activityPlatform = resolvedPlatform
            val response = memoryIntelligence.distillDailyMemoryWithRawResponse(
                payload.input,
                resolvedPlatform,
                activityRunId
            )
            rawResponseJson = response.rawResponseJson
            val proposal = response.proposal
                ?: run {
                    val reason = if (response.truncated) {
                        MEMORY_RESPONSE_TRUNCATED_REASON
                    } else {
                        response.errorCode ?: "daily_distillation_unavailable_or_invalid"
                    }
                    activityLogger.finishRunSafely(
                        activityRunId,
                        MemoryActivityStatus.FAILED,
                        resolvedPlatform.toMemoryActivityData(
                            inputCount = inputCount,
                            errorCode = reason
                        ),
                        expectedPhase = MemoryActivityPhase.MODEL_RESOLUTION
                    )
                    // A payload cut on the output cap reproduces byte for byte at temperature 0, so the
                    // automatic attempts would only replay the same failure.
                    if (response.truncated) {
                        recordFailureResponse(runningJob, reason, rawResponseJson)
                        return terminal(runningJob, reason)
                    }
                    return retryable(
                        runningJob,
                        reason,
                        rawResponseJson
                    )
                }
            runningJob = maintenanceScheduler.renewClaimedLease(runningJob)
            activityLogger.advanceRunSafely(
                activityRunId = activityRunId,
                expectedPhase = MemoryActivityPhase.GENERATION,
                nextPhase = MemoryActivityPhase.ORGANIZATION,
                data = resolvedPlatform.toMemoryActivityData(
                    inputCount = inputCount,
                    operationCount = proposal.operations.size
                )
            )
            val validation = runCatching {
                operationController.validateWithDiagnostics(payload.input, proposal.operations)
            }.getOrElse { throwable ->
                activityLogger.finishRunSafely(
                    activityRunId,
                    MemoryActivityStatus.FAILED,
                    resolvedPlatform.toMemoryActivityData(
                        inputCount = inputCount,
                        operationCount = proposal.operations.size,
                        errorCode = "invalid_daily_operations"
                    ),
                    expectedPhase = MemoryActivityPhase.ORGANIZATION
                )
                return retryable(
                    runningJob,
                    "invalid_daily_distillation_operations:${throwable.message}",
                    rawResponseJson
                )
            }
            if (proposal.operations.isNotEmpty() && validation.operations.isEmpty()) {
                activityLogger.finishRunSafely(
                    activityRunId,
                    MemoryActivityStatus.FAILED,
                    resolvedPlatform.toMemoryActivityData(
                        inputCount = inputCount,
                        operationCount = proposal.operations.size,
                        errorCode = "all_daily_operations_invalid",
                        errorDetail = validation.diagnostics.toActivityDetail()
                    ),
                    expectedPhase = MemoryActivityPhase.ORGANIZATION
                )
                return retryable(runningJob, "all_daily_operations_invalid", rawResponseJson)
            }
            val baseMarkdown = memoryFileStore.readLongTermMemory().getOrThrow()
            val rendered = runCatching {
                operationController.render(
                    input = payload.input,
                    baseMarkdown = baseMarkdown,
                    validatedOperations = validation.operations,
                    renderedAt = payload.input.createdAt
                )
            }.getOrElse { throwable ->
                rethrowInterruption(throwable)
                val currentHash = memoryFileStore.currentMemoryFileHash(MemoryFilePaths.LONG_TERM_MEMORY_FILE_NAME)
                    .getOrNull()
                if (currentHash != payload.input.targetBaseHash) {
                    transitionCheckpoint(
                        checkpoint = checkpoint,
                        newStatus = MemoryDistillationCheckpointStatus.STALE_TARGET_BASE,
                        newTargetSourceHash = checkpoint.targetSourceHash,
                        mutationGroupId = null,
                        processedAt = null
                    )
                    maintenanceScheduler.markDismissed(runningJob, MemoryDistillationCheckpointStatus.STALE_TARGET_BASE)
                    dailyDistillationScheduler.ensurePlanningJobs()
                    activityLogger.finishRunSafely(
                        activityRunId,
                        MemoryActivityStatus.SKIPPED,
                        resolvedPlatform.toMemoryActivityData(
                            inputCount = inputCount,
                            operationCount = proposal.operations.size,
                            errorCode = "daily_target_stale"
                        ),
                        expectedPhase = MemoryActivityPhase.ORGANIZATION
                    )
                    return MemoryDailyDistillationProcessResult(
                        status = MemoryDailyDistillationProcessResult.STATUS_TERMINAL,
                        jobId = job.jobId,
                        reason = MemoryDistillationCheckpointStatus.STALE_TARGET_BASE
                    )
                }
                activityLogger.finishRunSafely(
                    activityRunId,
                    MemoryActivityStatus.FAILED,
                    resolvedPlatform.toMemoryActivityData(
                        inputCount = inputCount,
                        operationCount = proposal.operations.size,
                        errorCode = "daily_render_failed"
                    ),
                    expectedPhase = MemoryActivityPhase.ORGANIZATION
                )
                return retryable(
                    runningJob,
                    "daily_distillation_render_failed:${throwable.message}",
                    rawResponseJson
                )
            }
            operationCount = validation.operations.size
            operationDiagnostics = validation.diagnostics
            recoveryDao.recordPendingDailyEvidenceDecisions(
                checkpointId = checkpoint.checkpointId,
                decisions = dailyEvidenceDecisionUpdates(payload.input, validation.operations),
                updatedAt = now()
            )
            mutation = runCatching {
                runningJob = maintenanceScheduler.renewClaimedLease(runningJob)
                memoryMutationCoordinator.prepare(
                    semanticJobId = job.jobId,
                    semanticBatchId = payload.input.batchId,
                    targets = rendered.targets
                )
            }.getOrElse { throwable ->
                rethrowInterruption(throwable)
                activityLogger.finishRunSafely(
                    activityRunId,
                    MemoryActivityStatus.FAILED,
                    resolvedPlatform.toMemoryActivityData(
                        inputCount = inputCount,
                        operationCount = proposal.operations.size,
                        errorCode = "daily_prepare_failed"
                    ),
                    expectedPhase = MemoryActivityPhase.ORGANIZATION
                )
                return retryable(
                    runningJob,
                    "daily_distillation_prepare_failed:${throwable.message}",
                    rawResponseJson
                )
            }
            if (BuildConfig.DEBUG) commitObserver.afterPrepared(mutation)
            checkpoint = transitionCheckpoint(
                checkpoint = checkpoint,
                newStatus = MemoryDistillationCheckpointStatus.PREPARED,
                newTargetSourceHash = rendered.targetSourceHash,
                mutationGroupId = mutation.group.groupId,
                processedAt = null
            )
        } else {
            activityLogger.advanceRunSafely(
                activityRunId = activityRunId,
                expectedPhase = MemoryActivityPhase.MODEL_RESOLUTION,
                nextPhase = MemoryActivityPhase.ORGANIZATION,
                data = MemoryActivityRunData(inputCount = inputCount)
            )
            checkpoint = alignCheckpointWithMutation(checkpoint, mutation)
        }

        val commitResult = runCatching {
            runningJob = maintenanceScheduler.renewClaimedLease(runningJob)
            memoryMutationCoordinator.reconcile(mutation)
        }.getOrElse { throwable ->
            rethrowInterruption(throwable)
            activityLogger.finishRunSafely(
                activityRunId,
                MemoryActivityStatus.FAILED,
                activityPlatform.activityData(
                    inputCount = inputCount,
                    operationCount = operationCount.takeIf { it > 0 },
                    errorCode = "daily_commit_failed"
                ),
                expectedPhase = MemoryActivityPhase.ORGANIZATION
            )
            return retryable(
                runningJob,
                "daily_distillation_commit_failed:${throwable.message}",
                rawResponseJson
            )
        }
        if (commitResult is MemoryMutationCommitResult.Conflict) {
            transitionCheckpoint(
                checkpoint = checkpoint,
                newStatus = MemoryDistillationCheckpointStatus.CONFLICT,
                newTargetSourceHash = checkpoint.targetSourceHash,
                mutationGroupId = commitResult.mutation.group.groupId,
                processedAt = now()
            )
            recordFailureResponse(runningJob, commitResult.reason, rawResponseJson)
            maintenanceScheduler.markFailedTerminal(
                runningJob,
                commitResult.reason
            )
            activityLogger.finishRunSafely(
                activityRunId,
                MemoryActivityStatus.FAILED,
                activityPlatform.activityData(
                    inputCount = inputCount,
                    operationCount = operationCount,
                    errorCode = "daily_commit_conflict"
                ),
                expectedPhase = MemoryActivityPhase.ORGANIZATION
            )
            dailyDistillationScheduler.ensurePlanningJobs()
            return MemoryDailyDistillationProcessResult(
                status = MemoryDailyDistillationProcessResult.STATUS_TERMINAL,
                jobId = runningJob.jobId,
                operationCount = operationCount,
                reason = commitResult.reason
            )
        }

        val committed = commitResult as MemoryMutationCommitResult.CanonicalCommitted
        if (BuildConfig.DEBUG) commitObserver.afterCanonicalFileCommit(committed.mutation)
        recoveryDao.finalizeDailyEvidenceDecisions(
            checkpointId = checkpoint.checkpointId,
            mutationGroupId = committed.mutation.group.groupId,
            pendingState = MemoryDailyEvidenceDecision.PENDING,
            finalDecisions = MemoryDailyEvidenceDecision.FINAL.toList(),
            decidedAt = now()
        )
        checkpoint = completeCheckpoint(checkpoint, committed.mutation)
        if (BuildConfig.DEBUG) commitObserver.afterCheckpointCompletion(checkpoint)
        maintenanceScheduler.markSucceeded(runningJob)
        memoryMutationCoordinator.acknowledgeSemanticCompletion(committed.mutation.group.groupId)
        dailyDistillationScheduler.ensurePlanningJobs()
        activityLogger.finishRunSafely(
            activityRunId,
            if (operationCount == 0 && !resumedMutation) {
                MemoryActivityStatus.NO_OP
            } else {
                MemoryActivityStatus.SUCCEEDED
            },
            activityPlatform.activityData(
                inputCount = inputCount,
                operationCount = operationCount,
                errorDetail = operationDiagnostics.toActivityDetail()
            ),
            expectedPhase = MemoryActivityPhase.ORGANIZATION
        )
        return MemoryDailyDistillationProcessResult(
            status = MemoryDailyDistillationProcessResult.STATUS_SUCCEEDED,
            jobId = runningJob.jobId,
            operationCount = operationCount
        )
    }

    override suspend fun finalizeRecoveredMutation(recovered: MemoryRecoveredSemanticMutation): Boolean {
        var checkpoint = recoveryDao.getDistillationCheckpointBySemanticJobId(recovered.semanticJobId) ?: return false
        val mutation = memoryMutationCoordinator.findBySemanticJobId(recovered.semanticJobId)
            ?: error("Recovered daily distillation mutation is missing")
        checkpoint = alignCheckpointWithMutation(checkpoint, mutation)
        if (recovered.terminalReason != null) {
            if (checkpoint.status != MemoryDistillationCheckpointStatus.CONFLICT) {
                transitionCheckpoint(
                    checkpoint = checkpoint,
                    newStatus = MemoryDistillationCheckpointStatus.CONFLICT,
                    newTargetSourceHash = checkpoint.targetSourceHash,
                    mutationGroupId = mutation.group.groupId,
                    processedAt = now()
                )
            }
        } else if (checkpoint.status != MemoryDistillationCheckpointStatus.COMPLETED) {
            completeCheckpoint(checkpoint, mutation)
        }
        recoveryDao.finalizeDailyEvidenceDecisions(
            checkpointId = checkpoint.checkpointId,
            mutationGroupId = mutation.group.groupId,
            pendingState = MemoryDailyEvidenceDecision.PENDING,
            finalDecisions = MemoryDailyEvidenceDecision.FINAL.toList(),
            decidedAt = now()
        )
        dailyDistillationScheduler.ensurePlanningJobs()
        return true
    }

    private fun decodePayload(job: MemoryMaintenanceJob): MemoryDailyDistillationJobPayload? = try {
        check(job.type == MemoryMaintenanceJobType.DISTILL_DAILY_NOTES)
        check(job.family == MemoryMaintenanceJobFamily.SEMANTIC)
        val rawInput = checkNotNull(json.parseToJsonElement(job.payloadJson).jsonObject["input"])
        val payload = if (rawInput.jsonObject.containsKey("windowId")) {
            json.decodeFromString<MemoryDailyDistillationJobPayload>(job.payloadJson)
        } else {
            val legacy = json.decodeFromString<LegacyMemoryDailyDistillationJobPayload>(job.payloadJson)
            legacy.toWindowPayload()
        }
        payload.also {
            check(payload.checkpointId.isNotBlank())
            check(payload.input.batchId.isNotBlank())
            check(payload.input.batchKey.isNotBlank())
            check(payload.input.windowId.isNotBlank())
            check(LocalDate.parse(payload.input.windowStartDate, DateTimeFormatter.ISO_LOCAL_DATE) <= LocalDate.parse(payload.input.windowEndDate, DateTimeFormatter.ISO_LOCAL_DATE))
            check(payload.input.windowSourceManifest.isNotEmpty())
            check(payload.input.windowSourceManifest.all { source ->
                source.sourcePath.matches(DAILY_SOURCE_REGEX) &&
                    source.sourceHash.matches(SHA_256_REGEX) &&
                    LocalDate.parse(source.sourceDate, DateTimeFormatter.ISO_LOCAL_DATE) < LocalDate.now(clock)
            })
            check(payload.input.windowSourceManifestHash.matches(SHA_256_REGEX))
            check(payload.input.targetBaseHash.matches(SHA_256_REGEX))
            check(payload.input.dailyEvidence.isNotEmpty())
            check(payload.input.dailyEvidence.map { evidence -> evidence.evidenceKey }.distinct().size == payload.input.dailyEvidence.size)
            check(payload.inputHash == rawInput.toString().sha256Utf8())
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private suspend fun checkpointFor(
        job: MemoryMaintenanceJob,
        payload: MemoryDailyDistillationJobPayload
    ): MemoryDistillationCheckpoint? {
        val checkpoint = recoveryDao.getDistillationCheckpointBySemanticJobId(job.jobId) ?: return null
        return checkpoint.takeIf { current ->
            current.checkpointId == payload.checkpointId &&
                current.windowId == payload.input.windowId &&
                current.windowSourceManifestHash == payload.input.windowSourceManifestHash &&
                current.batchKey == payload.input.batchKey &&
                current.targetSourcePath == MemoryFilePaths.LONG_TERM_MEMORY_FILE_NAME &&
                current.targetBaseHash == payload.input.targetBaseHash &&
                current.status in (
                    MemoryDistillationCheckpointStatus.RECOVERABLE +
                        MemoryDistillationCheckpointStatus.REPLANNABLE +
                        setOf(MemoryDistillationCheckpointStatus.COMPLETED, MemoryDistillationCheckpointStatus.CONFLICT)
                    )
        }
    }

    private fun validateFrozenSources(input: MemoryDailyDistillationFrozenInput): String? {
        if (!input.windowId.startsWith(LEGACY_WINDOW_PREFIX)) {
            val manifestHash = json.encodeToString(input.windowSourceManifest).sha256Utf8()
            if (manifestHash != input.windowSourceManifestHash) return MemoryDistillationCheckpointStatus.STALE_SOURCE
        }
        if (input.windowSourceManifest.any { source ->
                memoryFileStore.currentMemoryFileHash(source.sourcePath).getOrNull() != source.sourceHash
            }
        ) return MemoryDistillationCheckpointStatus.STALE_SOURCE
        val targetHash = memoryFileStore.currentMemoryFileHash(MemoryFilePaths.LONG_TERM_MEMORY_FILE_NAME).getOrNull()
        if (targetHash != input.targetBaseHash) return MemoryDistillationCheckpointStatus.STALE_TARGET_BASE
        return null
    }

    private fun dailyEvidenceDecisionUpdates(
        input: MemoryDailyDistillationFrozenInput,
        operations: List<MemoryDailyDistillationOperation>
    ): List<MemoryDailyEvidenceDecisionUpdate> {
        val evidenceByKey = input.dailyEvidence.associateBy(MemoryDailyDistillationEvidence::evidenceKey)
        return operations
            .filter { operation -> operation.action in setOf(
                MemoryDailyDistillationAction.CREATE,
                MemoryDailyDistillationAction.REPLACE,
                MemoryDailyDistillationAction.IGNORE
            ) }
            .flatMap { operation -> operation.evidenceKeys.map { key -> key to operation } }
            .groupBy({ (key, _) -> key }, { (_, operation) -> operation })
            .map { (key, evidenceOperations) ->
                val evidence = checkNotNull(evidenceByKey[key])
                val promote = evidenceOperations.firstOrNull { operation ->
                    operation.action in setOf(
                        MemoryDailyDistillationAction.CREATE,
                        MemoryDailyDistillationAction.REPLACE
                    )
                }
                MemoryDailyEvidenceDecisionUpdate(
                    evidenceKey = evidence.evidenceKey,
                    contentHash = evidence.contentHash,
                    decision = if (promote == null) {
                        MemoryDailyEvidenceDecision.IGNORED
                    } else {
                        MemoryDailyEvidenceDecision.PROMOTED
                    },
                    targetEntryId = promote?.targetMemoryId
                )
            }
    }

    private fun LegacyMemoryDailyDistillationJobPayload.toWindowPayload(): MemoryDailyDistillationJobPayload {
        val legacyInput = input
        val manifest = listOf(
            MemoryDailyDistillationSourceManifest(
                sourcePath = legacyInput.dailySourcePath,
                sourceDate = legacyInput.dailyDate,
                sourceHash = legacyInput.dailySourceHash
            )
        )
        return MemoryDailyDistillationJobPayload(
            checkpointId = checkpointId,
            input = MemoryDailyDistillationFrozenInput(
                batchId = legacyInput.batchId,
                batchKey = legacyInput.batchKey,
                windowId = "$LEGACY_WINDOW_PREFIX${legacyInput.dailyDate}",
                windowStartDate = legacyInput.dailyDate,
                windowEndDate = legacyInput.dailyDate,
                windowSourceManifest = manifest,
                windowSourceManifestHash = legacyInput.dailySourceHash,
                dailyEvidence = legacyInput.dailyEvidence.map { evidence ->
                    MemoryDailyDistillationEvidence(
                        evidenceKey = evidence.evidenceKey,
                        contentHash = listOf(
                            evidence.evidenceKey,
                            evidence.text,
                            evidence.type,
                            evidence.sensitivity,
                            evidence.source,
                            evidence.createdAt,
                            evidence.updatedAt
                        ).joinToString("\u0000").sha256Utf8(),
                        sourcePath = legacyInput.dailySourcePath,
                        sourceDate = legacyInput.dailyDate,
                        entryId = evidence.entryId,
                        text = evidence.text,
                        type = evidence.type,
                        sensitivity = evidence.sensitivity,
                        source = evidence.source,
                        createdAt = evidence.createdAt,
                        updatedAt = evidence.updatedAt,
                        lastObservedAt = evidence.updatedAt,
                        evidenceRefs = emptyList(),
                        observationDates = listOf(legacyInput.dailyDate)
                    )
                },
                existingMemories = legacyInput.existingMemories,
                targetBaseHash = legacyInput.targetBaseHash,
                createdAt = legacyInput.createdAt
            ),
            inputHash = inputHash
        )
    }

    private suspend fun alignCheckpointWithMutation(
        checkpoint: MemoryDistillationCheckpoint,
        mutation: MemoryPreparedMutation
    ): MemoryDistillationCheckpoint {
        if (checkpoint.status == MemoryDistillationCheckpointStatus.COMPLETED) return checkpoint
        val targetHash = mutation.receipts.singleOrNull { receipt ->
            receipt.sourcePath == MemoryFilePaths.LONG_TERM_MEMORY_FILE_NAME
        }?.targetSourceHash ?: checkpoint.targetBaseHash
        if (
            checkpoint.status == MemoryDistillationCheckpointStatus.PREPARED &&
            checkpoint.mutationGroupId == mutation.group.groupId &&
            checkpoint.targetSourceHash == targetHash
        ) {
            return checkpoint
        }
        check(checkpoint.status == MemoryDistillationCheckpointStatus.PENDING)
        return transitionCheckpoint(
            checkpoint = checkpoint,
            newStatus = MemoryDistillationCheckpointStatus.PREPARED,
            newTargetSourceHash = targetHash,
            mutationGroupId = mutation.group.groupId,
            processedAt = null
        )
    }

    private suspend fun completeCheckpoint(
        checkpoint: MemoryDistillationCheckpoint,
        mutation: MemoryPreparedMutation
    ): MemoryDistillationCheckpoint {
        if (checkpoint.status == MemoryDistillationCheckpointStatus.COMPLETED) return checkpoint
        val targetHash = mutation.receipts.singleOrNull { receipt ->
            receipt.sourcePath == MemoryFilePaths.LONG_TERM_MEMORY_FILE_NAME
        }?.targetSourceHash ?: checkpoint.targetBaseHash
        return transitionCheckpoint(
            checkpoint = checkpoint,
            newStatus = MemoryDistillationCheckpointStatus.COMPLETED,
            newTargetSourceHash = targetHash,
            mutationGroupId = mutation.group.groupId,
            processedAt = now()
        )
    }

    private suspend fun transitionCheckpoint(
        checkpoint: MemoryDistillationCheckpoint,
        newStatus: String,
        newTargetSourceHash: String,
        mutationGroupId: String?,
        processedAt: Long?
    ): MemoryDistillationCheckpoint {
        val changed = recoveryDao.transitionDistillationCheckpointCas(
            checkpointId = checkpoint.checkpointId,
            expectedStatus = checkpoint.status,
            expectedRowVersion = checkpoint.rowVersion,
            expectedWindowId = checkpoint.windowId,
            expectedWindowSourceManifestHash = checkpoint.windowSourceManifestHash,
            expectedBatchKey = checkpoint.batchKey,
            expectedSemanticJobId = checkpoint.semanticJobId,
            expectedTargetSourcePath = checkpoint.targetSourcePath,
            expectedTargetBaseHash = checkpoint.targetBaseHash,
            expectedTargetSourceHash = checkpoint.targetSourceHash,
            expectedMutationGroupId = checkpoint.mutationGroupId,
            newStatus = newStatus,
            newTargetSourceHash = newTargetSourceHash,
            mutationGroupId = mutationGroupId,
            updatedAt = now(),
            processedAt = processedAt
        )
        if (changed == 1) {
            return checkNotNull(recoveryDao.getDistillationCheckpointBySemanticJobId(checkpoint.semanticJobId))
        }
        val current = checkNotNull(recoveryDao.getDistillationCheckpointBySemanticJobId(checkpoint.semanticJobId))
        check(
            current.status == newStatus &&
                current.targetSourceHash == newTargetSourceHash &&
                (mutationGroupId == null || current.mutationGroupId == mutationGroupId) &&
                (processedAt == null || current.processedAt != null)
        ) { "Distillation checkpoint changed before its state transition" }
        return current
    }

    private suspend fun retryable(
        job: MemoryMaintenanceJob,
        reason: String,
        rawResponseJson: String? = null
    ): MemoryDailyDistillationProcessResult {
        recordFailureResponse(job, reason, rawResponseJson)
        val updated = maintenanceScheduler.markFailedRetryable(job, reason)
        val status = if (updated.status == MemoryMaintenanceJobStatus.FAILED_RETRYABLE) {
            MemoryDailyDistillationProcessResult.STATUS_RETRYABLE
        } else {
            MemoryDailyDistillationProcessResult.STATUS_TERMINAL
        }
        return MemoryDailyDistillationProcessResult(status = status, jobId = job.jobId, reason = reason)
    }

    private fun recordFailureResponse(
        job: MemoryMaintenanceJob,
        reason: String,
        rawResponseJson: String?
    ) {
        rawResponseJson?.let { response ->
            runCatching { failureResponseStore.record(job, reason, response) }
        }
    }

    private suspend fun terminal(
        job: MemoryMaintenanceJob,
        reason: String
    ): MemoryDailyDistillationProcessResult {
        if (job.status == MemoryMaintenanceJobStatus.RUNNING) {
            maintenanceScheduler.markFailedTerminal(job, reason)
        }
        return MemoryDailyDistillationProcessResult(
            status = MemoryDailyDistillationProcessResult.STATUS_TERMINAL,
            jobId = job.jobId,
            reason = reason
        )
    }

    private fun terminalResultOrNull(job: MemoryMaintenanceJob): MemoryDailyDistillationProcessResult? = when (job.status) {
        MemoryMaintenanceJobStatus.SUCCEEDED -> MemoryDailyDistillationProcessResult(
            status = MemoryDailyDistillationProcessResult.STATUS_DUPLICATE,
            jobId = job.jobId
        )
        MemoryMaintenanceJobStatus.BLOCKED_DEPENDENCY -> MemoryDailyDistillationProcessResult(
            status = MemoryDailyDistillationProcessResult.STATUS_BLOCKED,
            jobId = job.jobId,
            reason = job.blockedReason ?: job.lastError
        )
        MemoryMaintenanceJobStatus.FAILED_TERMINAL,
        MemoryMaintenanceJobStatus.DISMISSED -> MemoryDailyDistillationProcessResult(
            status = MemoryDailyDistillationProcessResult.STATUS_TERMINAL,
            jobId = job.jobId,
            reason = "job_${job.status}"
        )
        else -> null
    }

    private fun rethrowInterruption(throwable: Throwable) {
        if (throwable is CancellationException || throwable is MemoryMaintenanceLeaseLostException) throw throwable
    }

    private fun PlatformV2?.activityData(
        inputCount: Int? = null,
        operationCount: Int? = null,
        errorCode: String? = null,
        errorDetail: String? = null
    ): MemoryActivityRunData = this?.toMemoryActivityData(
        inputCount = inputCount,
        operationCount = operationCount,
        errorCode = errorCode,
        errorDetail = errorDetail
    ) ?: MemoryActivityRunData(
        inputCount = inputCount,
        operationCount = operationCount,
        errorCode = errorCode,
        errorDetail = errorDetail
    )

    private fun now(): Long = clock.instant().epochSecond

    private companion object {
        val SHA_256_REGEX = Regex("[0-9a-f]{64}")
        val DAILY_SOURCE_REGEX = Regex("memory/\\d{4}-\\d{2}-\\d{2}\\.md")
        const val LEGACY_WINDOW_PREFIX = "legacy:"
    }
}

interface MemoryDailyDistillationRecoveryFinalizer {
    suspend fun finalizeRecoveredMutation(recovered: MemoryRecoveredSemanticMutation): Boolean
}

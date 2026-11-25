package cn.nabr.chatwithchat.data.memory

import cn.nabr.chatwithchat.data.database.entity.MemoryMaintenanceJob
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.repository.SettingRepository

interface MemoryIntelligence {
    suspend fun rewriteImportedMemory(
        request: MemoryImportRequest,
        resolvedPlatform: PlatformV2
    ): MemoryImportProposal? = null

    suspend fun consolidateMemoryBatch(
        request: MemoryBatchConsolidationRequest,
        resolvedPlatform: PlatformV2
    ): MemoryBatchConsolidationProposal?

    suspend fun consolidateMemoryBatch(
        request: MemoryBatchConsolidationRequest,
        resolvedPlatform: PlatformV2,
        activityRunId: String
    ): MemoryBatchConsolidationProposal? = consolidateMemoryBatch(request, resolvedPlatform)

    suspend fun consolidateMemoryBatchWithRawResponse(
        request: MemoryBatchConsolidationRequest,
        resolvedPlatform: PlatformV2,
        activityRunId: String
    ): MemoryModelProposalResponse<MemoryBatchConsolidationProposal> = MemoryModelProposalResponse(
        proposal = consolidateMemoryBatch(request, resolvedPlatform, activityRunId)
    )

    suspend fun distillDailyMemory(
        request: MemoryDailyDistillationFrozenInput,
        resolvedPlatform: PlatformV2
    ): MemoryDailyDistillationProposal?

    suspend fun distillDailyMemory(
        request: MemoryDailyDistillationFrozenInput,
        resolvedPlatform: PlatformV2,
        activityRunId: String
    ): MemoryDailyDistillationProposal? = distillDailyMemory(request, resolvedPlatform)

    suspend fun distillDailyMemoryWithRawResponse(
        request: MemoryDailyDistillationFrozenInput,
        resolvedPlatform: PlatformV2,
        activityRunId: String
    ): MemoryModelProposalResponse<MemoryDailyDistillationProposal> = MemoryModelProposalResponse(
        proposal = distillDailyMemory(request, resolvedPlatform, activityRunId)
    )

    suspend fun consolidateLongTermMemory(
        request: MemoryLongTermConsolidationPartitionRequest,
        resolvedPlatform: PlatformV2
    ): MemoryLongTermConsolidationProposal?

    suspend fun consolidateLongTermMemory(
        request: MemoryLongTermConsolidationPartitionRequest,
        resolvedPlatform: PlatformV2,
        activityRunId: String
    ): MemoryLongTermConsolidationProposal? = consolidateLongTermMemory(request, resolvedPlatform)

    suspend fun consolidateLongTermMemoryWithRawResponse(
        request: MemoryLongTermConsolidationPartitionRequest,
        resolvedPlatform: PlatformV2,
        activityRunId: String
    ): MemoryModelProposalResponse<MemoryLongTermConsolidationProposal> = MemoryModelProposalResponse(
        proposal = consolidateLongTermMemory(request, resolvedPlatform, activityRunId)
    )
}

/**
 * Activity error code and maintenance job failure reason for a model payload that stopped on the
 * provider's output token cap. Kept distinct from an unparseable payload: the text is cut mid-token, so it
 * says nothing about whether the model can format JSON, and retrying is futile rather than merely unlucky.
 */
internal const val MEMORY_RESPONSE_TRUNCATED_REASON = "response_truncated"
internal const val MEMORY_MODEL_CALL_FAILED = "model_call_failed"
internal const val MEMORY_MODEL_CALL_TIMEOUT = "model_call_timeout"

/** Keeps the exact model payload available to the maintenance service if its later safety checks fail. */
data class MemoryModelProposalResponse<T>(
    val proposal: T?,
    val rawResponseJson: String? = null,
    /**
     * The payload stopped on the provider's output token cap, so it is cut mid-token. Retrying is
     * pointless: memory calls run at temperature 0 and reproduce the same cut, so the caller should fail
     * the job terminally instead of spending its automatic attempts.
     */
    val truncated: Boolean = false,
    val errorCode: String? = null
)

internal sealed interface ClaimedMemoryModelBinding {
    data class Resolved(
        val job: MemoryMaintenanceJob,
        val platform: PlatformV2
    ) : ClaimedMemoryModelBinding

    data class Unavailable(
        val reason: MemoryModelUnavailableReason
    ) : ClaimedMemoryModelBinding
}

internal suspend fun resolveClaimedMemoryModel(
    job: MemoryMaintenanceJob,
    settingRepository: SettingRepository,
    modelResolver: MemoryModelResolver,
    maintenanceScheduler: MemoryMaintenanceScheduler
): ClaimedMemoryModelBinding {
    val bindingValues = listOf(job.resolvedPlatformUid, job.resolvedModelId, job.resolvedAt)
    require(bindingValues.all { value -> value == null } || bindingValues.all { value -> value != null }) {
        "partial memory maintenance job model binding"
    }
    val resolution = if (job.resolvedPlatformUid == null) {
        modelResolver.resolvePreference(settingRepository.fetchMemoryModelPreference())
    } else {
        modelResolver.resolveFrozen(
            platformUid = checkNotNull(job.resolvedPlatformUid),
            modelId = checkNotNull(job.resolvedModelId)
        )
    }
    return when (resolution) {
        is MemoryModelResolution.Unavailable -> ClaimedMemoryModelBinding.Unavailable(resolution.reason)
        is MemoryModelResolution.Resolved -> {
            val boundJob = if (job.resolvedPlatformUid == null) {
                maintenanceScheduler.bindResolvedModel(
                    job = job,
                    platformUid = resolution.platform.uid,
                    modelId = resolution.platform.model
                )
            } else {
                job
            }
            ClaimedMemoryModelBinding.Resolved(boundJob, resolution.platform)
        }
    }
}

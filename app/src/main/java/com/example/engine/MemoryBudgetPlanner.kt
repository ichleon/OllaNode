package com.example.engine

import android.app.ActivityManager
import android.content.Context

enum class ModelLoadMode {
    STANDARD_RAM,
    LOW_RAM_MMAP,
    BLOCKED_EXCEEDS_RAM
}

data class MemorySnapshot(
    val totalRamBytes: Long,
    val availableRamBytes: Long
) {
    val safeTotalBudgetBytes: Long
        get() = (totalRamBytes - MemoryBudgetPlanner.RESERVED_SYSTEM_RAM_BYTES)
            .coerceAtLeast(MemoryBudgetPlanner.MIN_SAFE_BUDGET_BYTES)

    val safeAvailableBudgetBytes: Long
        get() = (availableRamBytes - MemoryBudgetPlanner.AVAILABLE_HEADROOM_BYTES)
            .coerceAtLeast(MemoryBudgetPlanner.MIN_FREE_BUDGET_BYTES)
}

data class ModelLoadPlan(
    val mode: ModelLoadMode,
    val useMmap: Boolean,
    val useMlock: Boolean = false,
    val effectiveContextLength: Int,
    val batchSize: Int,
    val modelSizeBytes: Long,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val safeTotalBudgetBytes: Long,
    val exceedsTotalBudget: Boolean,
    val exceedsAvailableBudget: Boolean,
    val shortLabel: String
) {
    val canAttemptLoad: Boolean
        get() = mode != ModelLoadMode.BLOCKED_EXCEEDS_RAM

    val isExtremeOverflow: Boolean
        get() = totalRamBytes > 0L && modelSizeBytes > totalRamBytes
}

object MemoryBudgetPlanner {
    // Reserve 1.5 GiB for Android OS, system services, compute buffers, and app heap (max - 1.5 GB rule)
    const val RESERVED_SYSTEM_RAM_BYTES: Long = 1_536L * 1024L * 1024L

    // Additional buffer below currently free RAM so foreground apps/UI don't trigger LMK
    const val AVAILABLE_HEADROOM_BYTES: Long = 512L * 1024L * 1024L

    const val MIN_SAFE_BUDGET_BYTES: Long = 512L * 1024L * 1024L
    const val MIN_FREE_BUDGET_BYTES: Long = 256L * 1024L * 1024L

    const val STANDARD_BATCH_SIZE: Int = 512
    const val LOW_FREE_BATCH_SIZE: Int = 256

    private const val GB = 1024L * 1024L * 1024L

    fun readSnapshot(context: Context): MemorySnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        return MemorySnapshot(
            totalRamBytes = info.totalMem.coerceAtLeast(0L),
            availableRamBytes = info.availMem.coerceAtLeast(0L)
        )
    }

    fun planLoad(
        modelSizeBytes: Long,
        requestedContextLength: Int,
        snapshot: MemorySnapshot
    ): ModelLoadPlan {
        val clampedRequestedCtx = requestedContextLength.coerceIn(512, 8192)
        val safeTotal = snapshot.safeTotalBudgetBytes
        val safeAvailable = snapshot.safeAvailableBudgetBytes

        val hasTotalInfo = snapshot.totalRamBytes > 0L
        val hasAvailInfo = snapshot.availableRamBytes > 0L

        val exceedsTotal = hasTotalInfo && modelSizeBytes > safeTotal
        val exceedsAvail = hasAvailInfo && modelSizeBytes > safeAvailable

        return if (exceedsTotal) {
            // Hard safety block: llama.cpp's CPU_REPACK + runtime buffers + lack of large disk swap
            // on Android cause uncatchable kernel SIGKILL even with use_mmap = true.
            ModelLoadPlan(
                mode = ModelLoadMode.BLOCKED_EXCEEDS_RAM,
                useMmap = true,
                useMlock = false,
                effectiveContextLength = 512,
                batchSize = LOW_FREE_BATCH_SIZE,
                modelSizeBytes = modelSizeBytes,
                totalRamBytes = snapshot.totalRamBytes,
                availableRamBytes = snapshot.availableRamBytes,
                safeTotalBudgetBytes = safeTotal,
                exceedsTotalBudget = true,
                exceedsAvailableBudget = exceedsAvail,
                shortLabel = "Blockiert (größer als RAM − 1,5 GB)"
            )
        } else if (exceedsAvail) {
            val isHeavyFit = hasTotalInfo && modelSizeBytes > (safeTotal * 0.65).toLong()
            val ctx = clampedRequestedCtx.coerceAtMost(if (isHeavyFit) 512 else 1024)
            val batch = if (isHeavyFit) 128 else LOW_FREE_BATCH_SIZE
            ModelLoadPlan(
                mode = ModelLoadMode.LOW_RAM_MMAP,
                useMmap = true,
                useMlock = false,
                effectiveContextLength = ctx,
                batchSize = batch,
                modelSizeBytes = modelSizeBytes,
                totalRamBytes = snapshot.totalRamBytes,
                availableRamBytes = snapshot.availableRamBytes,
                safeTotalBudgetBytes = safeTotal,
                exceedsTotalBudget = false,
                exceedsAvailableBudget = true,
                shortLabel = "mmap · Sparmodus (Ctx $ctx, Batch $batch)"
            )
        } else {
            ModelLoadPlan(
                mode = ModelLoadMode.STANDARD_RAM,
                useMmap = false,
                useMlock = false,
                effectiveContextLength = clampedRequestedCtx,
                batchSize = STANDARD_BATCH_SIZE,
                modelSizeBytes = modelSizeBytes,
                totalRamBytes = snapshot.totalRamBytes,
                availableRamBytes = snapshot.availableRamBytes,
                safeTotalBudgetBytes = safeTotal,
                exceedsTotalBudget = false,
                exceedsAvailableBudget = false,
                shortLabel = "RAM-Modus (Ctx $clampedRequestedCtx)"
            )
        }
    }

    fun recommendedMaxModelHint(safeTotalBudgetBytes: Long): String {
        val safeGb = safeTotalBudgetBytes / GB.toDouble()
        return when {
            safeGb >= 9.0 -> "Qwen3 30B-A3B MoE (IQ2_XXS, ~7,6 GB) oder Qwen2.5 14B (IQ4_XS / IQ3_M, ~6,9–8,1 GB)"
            safeGb >= 7.0 -> "Qwen2.5 14B (IQ3_M, ~6,9 GB) oder Qwen2.5 7B (Q4_K_M, ~4,7 GB)"
            safeGb >= 5.0 -> "Qwen2.5 7B (Q4_K_M, ~4,7 GB) oder Qwen2.5 3B (Q4_K_M, ~1,9 GB)"
            safeGb >= 3.0 -> "Qwen2.5 3B (Q4_K_M, ~1,9 GB)"
            else -> "Qwen2.5 1.5B (Q4_K_M, ~1,1 GB)"
        }
    }
}

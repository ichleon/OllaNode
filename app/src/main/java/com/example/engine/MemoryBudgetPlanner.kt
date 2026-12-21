package com.example.engine

import android.app.ActivityManager
import android.content.Context

enum class ModelLoadMode {
    STANDARD_RAM,
    LOW_RAM_MMAP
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
    val isExtremeOverflow: Boolean
        get() = totalRamBytes > 0L && modelSizeBytes > totalRamBytes
}

object MemoryBudgetPlanner {
    // Reserve 1.5 GiB for Android OS, system services, and app heap (max - 1.5 GB rule)
    const val RESERVED_SYSTEM_RAM_BYTES: Long = 1_536L * 1024L * 1024L

    // Additional buffer below currently free RAM so foreground apps/UI don't trigger LMK
    const val AVAILABLE_HEADROOM_BYTES: Long = 512L * 1024L * 1024L

    const val MIN_SAFE_BUDGET_BYTES: Long = 512L * 1024L * 1024L
    const val MIN_FREE_BUDGET_BYTES: Long = 256L * 1024L * 1024L

    const val STANDARD_BATCH_SIZE: Int = 512
    const val LOW_FREE_BATCH_SIZE: Int = 256
    const val OVERFLOW_BATCH_SIZE: Int = 128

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
            val ctx = clampedRequestedCtx.coerceAtMost(512)
            ModelLoadPlan(
                mode = ModelLoadMode.LOW_RAM_MMAP,
                useMmap = true,
                useMlock = false,
                effectiveContextLength = ctx,
                batchSize = OVERFLOW_BATCH_SIZE,
                modelSizeBytes = modelSizeBytes,
                totalRamBytes = snapshot.totalRamBytes,
                availableRamBytes = snapshot.availableRamBytes,
                safeTotalBudgetBytes = safeTotal,
                exceedsTotalBudget = true,
                exceedsAvailableBudget = exceedsAvail,
                shortLabel = "mmap · Low-RAM (Ctx $ctx, Batch $OVERFLOW_BATCH_SIZE)"
            )
        } else if (exceedsAvail) {
            val ctx = clampedRequestedCtx.coerceAtMost(1024)
            ModelLoadPlan(
                mode = ModelLoadMode.LOW_RAM_MMAP,
                useMmap = true,
                useMlock = false,
                effectiveContextLength = ctx,
                batchSize = LOW_FREE_BATCH_SIZE,
                modelSizeBytes = modelSizeBytes,
                totalRamBytes = snapshot.totalRamBytes,
                availableRamBytes = snapshot.availableRamBytes,
                safeTotalBudgetBytes = safeTotal,
                exceedsTotalBudget = false,
                exceedsAvailableBudget = true,
                shortLabel = "mmap · Sparmodus (Ctx $ctx, Batch $LOW_FREE_BATCH_SIZE)"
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
}

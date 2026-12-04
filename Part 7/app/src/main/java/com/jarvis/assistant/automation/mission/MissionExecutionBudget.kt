package com.jarvis.assistant.automation.mission

/** Bounds planner- and persistence-supplied values before arithmetic or dispatch. */
internal data class MissionExecutionBudget private constructor(
    val attemptTimeoutMs: Long,
    val maxRetries: Int,
) {
    val overallTimeoutMs: Long get() = attemptTimeoutMs * (maxRetries + 1L) + 2_000L

    companion object {
        fun from(
            requestedTimeoutMs: Long,
            requestedRetries: Int,
            registryAllowsRetry: Boolean,
            stepAllowsRetry: Boolean,
            consequential: Boolean,
        ): MissionExecutionBudget {
            val retries = if (registryAllowsRetry && stepAllowsRetry && !consequential) {
                requestedRetries.coerceIn(0, 2)
            } else 0
            return MissionExecutionBudget(requestedTimeoutMs.coerceIn(1L, 120_000L), retries)
        }
    }
}

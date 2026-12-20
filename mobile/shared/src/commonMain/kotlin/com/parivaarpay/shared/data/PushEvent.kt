package com.parivaarpay.shared.data

/**
 * Data-only FCM payload sent by the backend outbox dispatcher (PRODUCT §13,
 * BACKEND §4). Never contains VPAs, payee names or amounts.
 */
data class PushEvent(
    val type: String,
    val familyId: String? = null,
    val entityId: String? = null,
    val version: Int? = null,
    val priority: String = "normal",
    val status: String? = null,
    val riskLevel: String? = null,
) {
    val isHighPriority: Boolean get() = priority.equals("high", ignoreCase = true)
}

object PushEventParser {
    fun parse(data: Map<String, String>): PushEvent? {
        val type = data["type"]?.trim().orEmpty()
        if (type.isEmpty()) return null
        return PushEvent(
            type = type,
            familyId = data["familyId"]?.trim()?.takeIf { it.isNotEmpty() },
            entityId = data["entityId"]?.trim()?.takeIf { it.isNotEmpty() },
            version = data["version"]?.trim()?.toIntOrNull(),
            priority = data["priority"]?.trim()?.lowercase().orEmpty().ifEmpty { "normal" },
            status = data["status"]?.trim()?.takeIf { it.isNotEmpty() },
            riskLevel = data["riskLevel"]?.trim()?.takeIf { it.isNotEmpty() },
        )
    }
}

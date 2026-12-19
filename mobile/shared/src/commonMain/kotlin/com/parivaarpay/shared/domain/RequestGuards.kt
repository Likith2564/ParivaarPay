package com.parivaarpay.shared.domain

/** Payment request states (docs/PRODUCT.md §11.1, docs/BACKEND.md D-7). */
enum class RequestStatus {
    PENDING,
    APPROVING,
    PAID,
    FAILED,
    UNCONFIRMED,
    DECLINED,
    EXPIRED,
    CANCELLED;

    val isTerminal: Boolean
        get() = this == PAID || this == FAILED || this == DECLINED || this == EXPIRED || this == CANCELLED

    val isAwaitingFamily: Boolean
        get() = this == PENDING || this == APPROVING || this == UNCONFIRMED

    companion object {
        fun from(raw: String?): RequestStatus? =
            raw?.trim()?.uppercase()?.let { v -> entries.firstOrNull { it.name == v } }
    }
}

object Roles {
    const val ADMIN = "ADMIN"
    const val APPROVER = "APPROVER"
    const val PROTECTED = "PROTECTED"

    fun isApprover(role: String?): Boolean = role == ADMIN || role == APPROVER
    fun isAdmin(role: String?): Boolean = role == ADMIN
}

object MemberStatuses {
    const val PENDING_CONFIRMATION = "PENDING_CONFIRMATION"
    const val ACTIVE = "ACTIVE"
    const val REMOVED = "REMOVED"
}

object RiskLevels {
    const val GREEN = "GREEN"
    const val YELLOW = "YELLOW"
    const val RED = "RED"
}

object RequestStatuses {
    const val PENDING = "PENDING"
    const val APPROVING = "APPROVING"
    const val PAID = "PAID"
    const val FAILED = "FAILED"
    const val UNCONFIRMED = "UNCONFIRMED"
    const val DECLINED = "DECLINED"
    const val EXPIRED = "EXPIRED"
    const val CANCELLED = "CANCELLED"
}

object DeclineCodes {
    const val SUSPICIOUS = "SUSPICIOUS"
    const val WRONG_AMOUNT = "WRONG_AMOUNT"
    const val NOT_RECOGNISED = "NOT_RECOGNISED"
    const val DUPLICATE = "DUPLICATE"
    const val OTHER = "OTHER"

    val all: List<String> = listOf(SUSPICIOUS, WRONG_AMOUNT, NOT_RECOGNISED, DUPLICATE, OTHER)
}

/** Stable risk reason codes emitted by backend/internal/risk (risk-v1). */
object RiskCodes {
    const val UNKNOWN_CALL = "UNKNOWN_CALL"
    const val WHATSAPP_UNKNOWN_CALL = "WHATSAPP_UNKNOWN_CALL"
    const val UNKNOWN_CALL_LONG = "UNKNOWN_CALL_LONG"
    const val INTERNATIONAL_CALL = "INTERNATIONAL_CALL"
    const val SCREEN_SHARE_APP = "SCREEN_SHARE_APP"
    const val PERSON_NOT_SHOP = "PERSON_NOT_SHOP"
    const val NEW_PAYEE = "NEW_PAYEE"
    const val AMOUNT_UNUSUAL = "AMOUNT_UNUSUAL"
    const val LARGE_AMOUNT = "LARGE_AMOUNT"
    const val NIGHT_TIME = "NIGHT_TIME"
    const val QR_FROM_IMAGE = "QR_FROM_IMAGE"
    const val VERIFIED_INSTITUTION_CALL = "VERIFIED_INSTITUTION_CALL"
    const val SAVED_SHOP = "SAVED_SHOP"
}

/**
 * Client-side guards mirroring backend transitions. The server remains the
 * source of truth; these only keep the UI honest.
 */
object RequestGuards {
    const val RED_GATE_WAIT_MS: Long = 60_000L
    const val POLL_INTERVAL_MS: Long = 1_500L

    fun canRequestApprove(role: String?, status: String?, requesterId: String?, actorId: String?): Boolean =
        Roles.isApprover(role) && actorId != null && actorId != requesterId && status == RequestStatuses.PENDING

    fun canCosign(requestStatus: String?, cosignRequired: Boolean, cosignedBy: String?, actorRole: String?): Boolean =
        cosignRequired && cosignedBy == null && Roles.isApprover(actorRole) && requestStatus == RequestStatuses.PENDING

    fun cosignBlocksPay(cosignRequired: Boolean, cosignedBy: String?): Boolean =
        cosignRequired && cosignedBy == null

    fun canDecline(role: String?, status: String?, launchedAt: String?): Boolean {
        if (!Roles.isApprover(role)) return false
        return when (status) {
            RequestStatuses.PENDING -> true
            RequestStatuses.APPROVING -> launchedAt == null
            else -> false
        }
    }

    fun canCancel(actorId: String?, requesterId: String?, status: String?): Boolean =
        actorId != null && actorId == requesterId && status == RequestStatuses.PENDING

    fun canReleaseLock(role: String?, actorId: String?, lockHolderId: String?, status: String?, launchedAt: String?): Boolean {
        if (status != RequestStatuses.APPROVING || launchedAt != null) return false
        return role == Roles.ADMIN || (actorId != null && actorId == lockHolderId)
    }

    /** F-APR-04: red requests require Call Maa first or a 60 s wait. */
    fun isRedGateSatisfied(riskLevel: String?, callTapped: Boolean, elapsedMillis: Long): Boolean {
        if (riskLevel != RiskLevels.RED) return true
        return callTapped || elapsedMillis >= RED_GATE_WAIT_MS
    }

    fun redGateRemainingSeconds(riskLevel: String?, callTapped: Boolean, elapsedMillis: Long): Int {
        if (riskLevel != RiskLevels.RED || callTapped) return 0
        val remaining = RED_GATE_WAIT_MS - elapsedMillis
        if (remaining <= 0) return 0
        return ((remaining + 999) / 1000).toInt()
    }

    /** Approver-side "Did the payment go through?" is offered on UNCONFIRMED. */
    fun needsConfirm(role: String?, status: String?, requesterId: String?, actorId: String?): Boolean =
        Roles.isApprover(role) && status == RequestStatuses.UNCONFIRMED && actorId != requesterId
}

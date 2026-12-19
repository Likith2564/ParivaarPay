package com.parivaarpay.shared.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RequestGuardsTest {
    @Test
    fun statusGroups() {
        assertTrue(RequestStatus.PAID.isTerminal)
        assertTrue(RequestStatus.FAILED.isTerminal)
        assertTrue(RequestStatus.DECLINED.isTerminal)
        assertTrue(RequestStatus.EXPIRED.isTerminal)
        assertTrue(RequestStatus.CANCELLED.isTerminal)
        assertFalse(RequestStatus.PENDING.isTerminal)
        assertFalse(RequestStatus.APPROVING.isTerminal)
        assertFalse(RequestStatus.UNCONFIRMED.isTerminal)
        assertTrue(RequestStatus.PENDING.isAwaitingFamily)
        assertTrue(RequestStatus.APPROVING.isAwaitingFamily)
        assertTrue(RequestStatus.UNCONFIRMED.isAwaitingFamily)
        assertEquals(RequestStatus.APPROVING, RequestStatus.from("approving"))
        assertEquals(null, RequestStatus.from("NOPE"))
    }

    @Test
    fun redGateRequiresCallOrSixtySeconds() {
        assertTrue(RequestGuards.isRedGateSatisfied("GREEN", false, 0))
        assertTrue(RequestGuards.isRedGateSatisfied("YELLOW", false, 0))
        assertFalse(RequestGuards.isRedGateSatisfied("RED", false, 0))
        assertFalse(RequestGuards.isRedGateSatisfied("RED", false, 59_999))
        assertTrue(RequestGuards.isRedGateSatisfied("RED", false, 60_000))
        assertTrue(RequestGuards.isRedGateSatisfied("RED", true, 0))
        assertEquals(60, RequestGuards.redGateRemainingSeconds("RED", false, 0))
        assertEquals(1, RequestGuards.redGateRemainingSeconds("RED", false, 59_001))
        assertEquals(0, RequestGuards.redGateRemainingSeconds("RED", true, 0))
        assertEquals(0, RequestGuards.redGateRemainingSeconds("GREEN", false, 0))
    }

    @Test
    fun approverGuards() {
        assertTrue(RequestGuards.canRequestApprove("APPROVER", "PENDING", "req", "me"))
        assertTrue(RequestGuards.canRequestApprove("ADMIN", "PENDING", "req", "me"))
        assertFalse(RequestGuards.canRequestApprove("PROTECTED", "PENDING", "req", "me"))
        assertFalse(RequestGuards.canRequestApprove("APPROVER", "PENDING", "me", "me"))
        assertFalse(RequestGuards.canRequestApprove("APPROVER", "APPROVING", "req", "me"))

        assertTrue(RequestGuards.canCosign("PENDING", true, null, "APPROVER"))
        assertFalse(RequestGuards.canCosign("PENDING", false, null, "APPROVER"))
        assertFalse(RequestGuards.canCosign("PENDING", true, "other", "APPROVER"))
        assertTrue(RequestGuards.cosignBlocksPay(true, null))
        assertFalse(RequestGuards.cosignBlocksPay(true, "other"))
        assertFalse(RequestGuards.cosignBlocksPay(false, null))

        assertTrue(RequestGuards.canDecline("APPROVER", "PENDING", null))
        assertTrue(RequestGuards.canDecline("ADMIN", "APPROVING", null))
        assertFalse(RequestGuards.canDecline("APPROVER", "APPROVING", "2026-01-01T00:00:00Z"))
        assertFalse(RequestGuards.canDecline("PROTECTED", "PENDING", null))
        assertFalse(RequestGuards.canDecline("APPROVER", "PAID", null))

        assertTrue(RequestGuards.canCancel("me", "me", "PENDING"))
        assertFalse(RequestGuards.canCancel("me", "other", "PENDING"))
        assertFalse(RequestGuards.canCancel("me", "me", "APPROVING"))

        assertTrue(RequestGuards.needsConfirm("APPROVER", "UNCONFIRMED", "req", "me"))
        assertFalse(RequestGuards.needsConfirm("APPROVER", "UNCONFIRMED", "me", "me"))
        assertFalse(RequestGuards.needsConfirm("PROTECTED", "UNCONFIRMED", "req", "me"))
    }

    @Test
    fun lockReleaseGuards() {
        assertTrue(RequestGuards.canReleaseLock("APPROVER", "me", "me", "APPROVING", null))
        assertTrue(RequestGuards.canReleaseLock("ADMIN", "me", "other", "APPROVING", null))
        assertFalse(RequestGuards.canReleaseLock("APPROVER", "me", "other", "APPROVING", null))
        assertFalse(RequestGuards.canReleaseLock("APPROVER", "me", "me", "APPROVING", "2026-01-01T00:00:00Z"))
        assertFalse(RequestGuards.canReleaseLock("ADMIN", "me", "me", "PENDING", null))
    }

    @Test
    fun inviteTokenExtraction() {
        val token = "AbCdEfGhIjKlMnOpQrStUv"
        assertEquals(token, InviteTokens.extract("https://parivaarpay.example/i/$token"))
        assertEquals(token, InviteTokens.extract("https://parivaarpay.example/i/$token?x=1"))
        assertEquals(token, InviteTokens.extract("  $token  "))
        assertEquals(null, InviteTokens.extract("https://parivaarpay.example/other"))
        assertEquals(null, InviteTokens.extract("short"))
        assertEquals(null, InviteTokens.extract(""))
    }
}

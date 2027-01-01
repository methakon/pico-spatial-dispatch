package dev.lekh.picodispatch.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialDispatchEngineTest {
    private fun fixedEngine(): SpatialDispatchEngine {
        var counter = 0
        return SpatialDispatchEngine(
            clock = { "2027-01-02T00:00:0${counter++}Z" },
            idGenerator = { prefix -> "$prefix-000${counter}" },
        )
    }

    @Test
    fun blocksRollbackOnHealthyService() {
        val engine = fixedEngine()
        val outcome = engine.stage("rollback", "auth-gateway")
        assertFalse(outcome.ok)
        assertEquals("POLICY_BLOCKED", outcome.code)
        assertNull(engine.stagedAction)
    }

    @Test
    fun rejectsUnknownServiceAndAction() {
        val engine = fixedEngine()
        assertEquals("UNKNOWN_SERVICE", engine.stage("rollback", "does-not-exist").code)
        assertEquals("UNKNOWN_ACTION", engine.stage("nuke", "payments-api").code)
        assertNull(engine.stagedAction)
    }

    @Test
    fun stagesAndConfirmsRollbackWithDeterministicHash() {
        val engine = fixedEngine()
        val staged = engine.stage("rollback", "payments-api", operator = "oncall-a")
        assertTrue(staged.ok)
        assertEquals("STAGED", staged.code)
        assertNotNull(engine.stagedAction)

        val confirmed = engine.confirm()
        assertTrue(confirmed.ok)
        assertEquals("EXECUTED", confirmed.code)
        assertNull(engine.stagedAction)

        val receipt = confirmed.receipt!!
        val expectedPayload = "${SpatialDispatchEngine.GENESIS_HASH}|${receipt.receiptId}|rollback|payments-api|oncall-a|${receipt.ts}"
        assertEquals(SpatialDispatchEngine.sha256(expectedPayload), receipt.hash)

        val updated = engine.services.first { it.id == "payments-api" }
        assertEquals("healthy", updated.status)
        assertEquals(0.5, updated.errorRatePct, 0.0001)
        assertEquals(13, updated.version)
        assertTrue(engine.verifyChain())
    }

    @Test
    fun enforcesOptimisticConcurrencyOnStaleVersion() {
        val engine = fixedEngine()
        assertTrue(engine.stage("pause", "auth-gateway").ok)
        val spike = engine.updateErrorRate("auth-gateway", 3.2)
        assertTrue(spike.ok)
        assertEquals("degraded", engine.services.first { it.id == "auth-gateway" }.status)

        val conflict = engine.confirm()
        assertFalse(conflict.ok)
        assertEquals("STALE_VERSION", conflict.code)
        assertNull(engine.stagedAction)
        assertTrue(engine.receipts.isEmpty())
    }

    @Test
    fun pauseAndResumeFollowPolicyGate() {
        val engine = fixedEngine()
        assertEquals("POLICY_BLOCKED", engine.stage("resume", "auth-gateway").code)

        assertTrue(engine.stage("pause", "auth-gateway").ok)
        assertTrue(engine.confirm().ok)
        assertEquals("paused", engine.services.first { it.id == "auth-gateway" }.status)

        assertEquals("POLICY_BLOCKED", engine.stage("pause", "auth-gateway").code)

        assertTrue(engine.stage("resume", "auth-gateway").ok)
        assertTrue(engine.confirm().ok)
        assertEquals("healthy", engine.services.first { it.id == "auth-gateway" }.status)
        assertTrue(engine.verifyChain())
    }

    @Test
    fun cancelClearsStagedActionWithoutMintingReceipt() {
        val engine = fixedEngine()
        assertTrue(engine.stage("rollback", "payments-api").ok)
        val cancelled = engine.cancel()
        assertTrue(cancelled.ok)
        assertEquals("CANCELLED", cancelled.code)
        assertNull(engine.stagedAction)
        assertTrue(engine.receipts.isEmpty())
    }

    @Test
    fun detectsHashMismatchAndPrevHashMismatchWithExactIndex() {
        val engine = fixedEngine()
        assertTrue(engine.stage("rollback", "payments-api").ok)
        assertTrue(engine.confirm().ok)
        assertTrue(engine.stage("pause", "email-worker").ok)
        assertTrue(engine.confirm().ok)
        assertTrue(engine.verifyChainDetailed().valid)

        val original = engine.receipts[1]
        engine.receipts[1] = original.copy(targetId = "auth-gateway")
        val hashReport = engine.verifyChainDetailed()
        assertFalse(hashReport.valid)
        assertEquals(1, hashReport.brokenIndex)
        assertTrue(hashReport.reason.startsWith("HASH_MISMATCH"))

        engine.receipts[1] = original.copy(prevHash = "f".repeat(64))
        val prevReport = engine.verifyChainDetailed()
        assertFalse(prevReport.valid)
        assertEquals(1, prevReport.brokenIndex)
        assertTrue(prevReport.reason.startsWith("PREV_HASH_MISMATCH"))
    }

    @Test
    fun exportsValidJsonReceiptEnvelope() {
        val engine = fixedEngine()
        assertTrue(engine.stage("rollback", "payments-api", operator = "alice").ok)
        assertTrue(engine.confirm().ok)
        val json = engine.exportReceiptsJson()
        assertTrue(json.contains(""""schema":"pico-spatial-dispatch/v1""""))
        assertTrue(json.contains(""""valid":true"""))
        assertTrue(json.contains(""""length":1"""))
        assertTrue(json.contains(""""operator":"alice""""))
    }
}

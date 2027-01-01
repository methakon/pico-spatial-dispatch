package dev.lekh.picodispatch.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialDispatchEngineTest {
    @Test
    fun blocksRollbackOnHealthyService() {
        val engine = SpatialDispatchEngine()
        val outcome = engine.stage("rollback", "auth-gateway")
        assertFalse(outcome.ok)
        assertNull(engine.stagedAction)
        assertTrue(outcome.message.contains("Policy gate blocked"))
    }

    @Test
    fun rejectsUnknownService() {
        val engine = SpatialDispatchEngine()
        val outcome = engine.stage("rollback", "does-not-exist")
        assertFalse(outcome.ok)
        assertNull(engine.stagedAction)
        assertTrue(outcome.message.contains("Unknown service"))
    }

    @Test
    fun stagesAndConfirmsRollbackWithReceipt() {
        val engine = SpatialDispatchEngine()
        val staged = engine.stage("rollback", "payments-api")
        assertTrue(staged.ok)
        assertNotNull(engine.stagedAction)

        val confirmed = engine.confirm()
        assertTrue(confirmed.ok)
        assertNull(engine.stagedAction)
        assertNotNull(confirmed.receipt)

        val updated = engine.services.first { it.id == "payments-api" }
        assertEquals("healthy", updated.status)
        assertEquals(0.5, updated.errorRatePct, 0.0001)
        assertEquals(13, updated.version)
        assertEquals(1, engine.receipts.size)
        assertEquals(SpatialDispatchEngine.GENESIS_HASH, engine.receipts[0].prevHash)
        assertTrue(engine.verifyChain())
    }

    @Test
    fun cancelClearsStagedActionWithoutMintingReceipt() {
        val engine = SpatialDispatchEngine()
        assertTrue(engine.stage("rollback", "payments-api").ok)
        val cancelled = engine.cancel()
        assertTrue(cancelled.ok)
        assertNull(engine.stagedAction)
        assertTrue(engine.receipts.isEmpty())
    }

    @Test
    fun detectsTamperedHashChain() {
        val engine = SpatialDispatchEngine()
        assertTrue(engine.stage("rollback", "payments-api").ok)
        assertTrue(engine.confirm().ok)
        assertTrue(engine.stage("pause", "email-worker").ok)
        assertTrue(engine.confirm().ok)
        assertTrue(engine.verifyChain())

        val tampered = engine.receipts[1].copy(targetId = "auth-gateway")
        engine.receipts[1] = tampered
        assertFalse(engine.verifyChain())
    }
}

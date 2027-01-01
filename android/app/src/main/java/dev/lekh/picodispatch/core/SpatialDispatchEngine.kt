package dev.lekh.picodispatch.core

import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

data class ServiceNode(
    val id: String,
    val status: String,
    val errorRatePct: Double,
    val maxErrorRatePct: Double,
    val version: Int = 1,
)

data class StagedSpatialAction(
    val id: String,
    val action: String,
    val targetId: String,
    val expectedVersion: Int,
)

data class AuditReceipt(
    val prevHash: String,
    val receiptId: String,
    val action: String,
    val targetId: String,
    val ts: String,
    val hash: String,
)

data class DispatchOutcome(
    val ok: Boolean,
    val message: String,
    val staged: StagedSpatialAction? = null,
    val receipt: AuditReceipt? = null,
)

/**
 * Pure Kotlin policy & SHA-256 hash-chain engine for PICO Spatial Command Board.
 * Zero Android/XR dependencies — runs directly in JVM unit tests and spatial UI panels.
 */
class SpatialDispatchEngine {
    companion object {
        val GENESIS_HASH: String = "0".repeat(64)

        fun sha256(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }

    val services = mutableListOf(
        ServiceNode("payments-api", "degraded", 4.8, 2.0, 12),
        ServiceNode("auth-gateway", "healthy", 0.2, 1.0, 8),
        ServiceNode("email-worker", "healthy", 0.6, 3.0, 5),
        ServiceNode("checkout-web", "healthy", 0.4, 1.5, 19),
    )

    val receipts = mutableListOf<AuditReceipt>()
    var stagedAction: StagedSpatialAction? = null
        private set

    fun stage(action: String, targetId: String): DispatchOutcome {
        val node = services.find { it.id == targetId }
            ?: return DispatchOutcome(false, "Unknown service: $targetId")
        if (action == "rollback" && node.errorRatePct <= node.maxErrorRatePct) {
            return DispatchOutcome(false, "Policy gate blocked rollback on $targetId (${node.errorRatePct}% <= ${node.maxErrorRatePct}%).")
        }
        val staged = StagedSpatialAction(
            id = "SP-${UUID.randomUUID().toString().take(6).uppercase()}",
            action = action,
            targetId = targetId,
            expectedVersion = node.version,
        )
        stagedAction = staged
        return DispatchOutcome(true, "Staged $action on $targetId. Confirm on the spatial modal to execute.", staged = staged)
    }

    fun confirm(): DispatchOutcome {
        val s = stagedAction ?: return DispatchOutcome(false, "No action staged.")
        val idx = services.indexOfFirst { it.id == s.targetId }
        if (idx < 0 || services[idx].version != s.expectedVersion) {
            stagedAction = null
            return DispatchOutcome(false, "Stale version; re-evaluate before confirming.")
        }
        val cur = services[idx]
        services[idx] = if (s.action == "rollback") {
            cur.copy(status = "healthy", errorRatePct = 0.5, version = cur.version + 1)
        } else {
            cur.copy(status = "paused", version = cur.version + 1)
        }
        val prev = receipts.lastOrNull()?.hash ?: GENESIS_HASH
        val id = "RCP-${UUID.randomUUID().toString().take(8).uppercase()}"
        val ts = Instant.now().toString()
        val hash = sha256("$prev|$id|${s.action}|${s.targetId}|$ts")
        val receipt = AuditReceipt(prev, id, s.action, s.targetId, ts, hash)
        receipts.add(receipt)
        stagedAction = null
        return DispatchOutcome(true, "Executed ${s.action} on ${s.targetId}. Receipt $id.", receipt = receipt)
    }

    fun cancel(): DispatchOutcome {
        val s = stagedAction ?: return DispatchOutcome(false, "Nothing staged.")
        stagedAction = null
        return DispatchOutcome(true, "Cancelled staged ${s.action} on ${s.targetId}.")
    }

    fun verifyChain(): Boolean {
        var prev = GENESIS_HASH
        for (r in receipts) {
            if (r.prevHash != prev) return false
            val expected = sha256("$prev|${r.receiptId}|${r.action}|${r.targetId}|${r.ts}")
            if (r.hash != expected) return false
            prev = r.hash
        }
        return true
    }
}

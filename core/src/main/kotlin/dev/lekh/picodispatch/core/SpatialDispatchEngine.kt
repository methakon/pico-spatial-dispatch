package dev.lekh.picodispatch.core

import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

enum class DispatchAction(val wireName: String) {
    ROLLBACK("rollback"),
    PAUSE("pause"),
    RESUME("resume");

    companion object {
        fun parse(raw: String): DispatchAction? = entries.find { it.wireName == raw.trim().lowercase() }
    }
}

data class ServiceNode(
    val id: String,
    val status: String,
    val errorRatePct: Double,
    val maxErrorRatePct: Double,
    val version: Int = 1,
    val owner: String = "platform",
) {
    val isBreachingSlo: Boolean get() = errorRatePct > maxErrorRatePct
}

data class StagedSpatialAction(
    val id: String,
    val action: String,
    val targetId: String,
    val operator: String,
    val expectedVersion: Int,
    val reason: String,
    val stagedAt: String,
)

data class AuditReceipt(
    val prevHash: String,
    val receiptId: String,
    val action: String,
    val targetId: String,
    val operator: String,
    val ts: String,
    val hash: String,
) {
    fun canonicalPayload(): String = "$prevHash|$receiptId|$action|$targetId|$operator|$ts"

    fun toJson(): String =
        """{"prevHash":"${escape(prevHash)}","receiptId":"${escape(receiptId)}","action":"${escape(action)}","targetId":"${escape(targetId)}","operator":"${escape(operator)}","ts":"${escape(ts)}","hash":"${escape(hash)}"}"""

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")
}

data class AuditChainReport(
    val valid: Boolean,
    val length: Int,
    val brokenIndex: Int? = null,
    val reason: String = "OK",
)

data class DispatchOutcome(
    val ok: Boolean,
    val code: String,
    val message: String,
    val staged: StagedSpatialAction? = null,
    val receipt: AuditReceipt? = null,
)

/**
 * Pure Kotlin policy gate, optimistic-concurrency staging engine, and SHA-256
 * hash-chain receipt log for PICO Spatial Command Board.
 *
 * Zero Android/XR dependencies — runs identically on JVM/CI, CLI demos, and
 * inside PICO OS 6 Spatial UI panels.
 */
class SpatialDispatchEngine(
    private val clock: () -> String = { Instant.now().toString() },
    private val idGenerator: (String) -> String = { prefix ->
        "$prefix-${UUID.randomUUID().toString().take(8).uppercase()}"
    },
) {
    companion object {
        val GENESIS_HASH: String = "0".repeat(64)

        fun sha256(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun canonicalPayload(
            prevHash: String,
            receiptId: String,
            action: String,
            targetId: String,
            operator: String,
            ts: String,
        ): String = "$prevHash|$receiptId|$action|$targetId|$operator|$ts"

        fun defaultServices(): MutableList<ServiceNode> = mutableListOf(
            ServiceNode("payments-api", "degraded", 4.8, 2.0, 12, "checkout-sre"),
            ServiceNode("auth-gateway", "healthy", 0.2, 1.0, 8, "identity"),
            ServiceNode("email-worker", "healthy", 0.6, 3.0, 5, "comms"),
            ServiceNode("checkout-web", "healthy", 0.4, 1.5, 19, "storefront"),
        )
    }

    val services: MutableList<ServiceNode> = defaultServices()
    val receipts: MutableList<AuditReceipt> = mutableListOf()

    var stagedAction: StagedSpatialAction? = null
        private set

    fun stage(rawAction: String, targetId: String, operator: String = "oncall-lead"): DispatchOutcome {
        val action = DispatchAction.parse(rawAction)
            ?: return DispatchOutcome(false, "UNKNOWN_ACTION", "Unsupported action: $rawAction")
        val node = services.find { it.id == targetId }
            ?: return DispatchOutcome(false, "UNKNOWN_SERVICE", "Unknown service: $targetId")

        val reason = when (action) {
            DispatchAction.ROLLBACK -> {
                if (!node.isBreachingSlo) {
                    return DispatchOutcome(
                        ok = false,
                        code = "POLICY_BLOCKED",
                        message = "Policy gate blocked rollback on $targetId (${node.errorRatePct}% <= ${node.maxErrorRatePct}% SLO limit).",
                    )
                }
                "SLO breached (${node.errorRatePct}% > ${node.maxErrorRatePct}%)"
            }
            DispatchAction.PAUSE -> {
                if (node.status == "paused") {
                    return DispatchOutcome(false, "POLICY_BLOCKED", "Policy gate blocked pause: $targetId is already paused.")
                }
                "Operator-requested traffic freeze"
            }
            DispatchAction.RESUME -> {
                if (node.status != "paused") {
                    return DispatchOutcome(false, "POLICY_BLOCKED", "Policy gate blocked resume: $targetId is not paused.")
                }
                "Restore paused service traffic"
            }
        }

        val staged = StagedSpatialAction(
            id = idGenerator("SP"),
            action = action.wireName,
            targetId = targetId,
            operator = operator.trim().ifEmpty { "oncall-lead" },
            expectedVersion = node.version,
            reason = reason,
            stagedAt = clock(),
        )
        stagedAction = staged
        return DispatchOutcome(
            ok = true,
            code = "STAGED",
            message = "Staged ${staged.action} on $targetId (${staged.id}, v${staged.expectedVersion}). Confirm on Panel 02 to execute.",
            staged = staged,
        )
    }

    fun confirm(): DispatchOutcome {
        val staged = stagedAction ?: return DispatchOutcome(false, "NOTHING_STAGED", "No action staged.")
        val idx = services.indexOfFirst { it.id == staged.targetId }
        if (idx < 0) {
            stagedAction = null
            return DispatchOutcome(false, "UNKNOWN_SERVICE", "Target service ${staged.targetId} no longer exists.")
        }
        val current = services[idx]
        if (current.version != staged.expectedVersion) {
            stagedAction = null
            return DispatchOutcome(
                ok = false,
                code = "STALE_VERSION",
                message = "Optimistic concurrency conflict on ${staged.targetId}: expected v${staged.expectedVersion}, found v${current.version}. Re-stage.",
            )
        }

        val next = when (DispatchAction.parse(staged.action)) {
            DispatchAction.ROLLBACK -> current.copy(status = "healthy", errorRatePct = 0.5, version = current.version + 1)
            DispatchAction.PAUSE -> current.copy(status = "paused", version = current.version + 1)
            DispatchAction.RESUME -> current.copy(
                status = if (current.isBreachingSlo) "degraded" else "healthy",
                version = current.version + 1,
            )
            null -> {
                stagedAction = null
                return DispatchOutcome(false, "UNKNOWN_ACTION", "Unsupported staged action: ${staged.action}")
            }
        }
        services[idx] = next

        val prev = receipts.lastOrNull()?.hash ?: GENESIS_HASH
        val id = idGenerator("RCP")
        val ts = clock()
        val hash = sha256(canonicalPayload(prev, id, staged.action, staged.targetId, staged.operator, ts))
        val receipt = AuditReceipt(prev, id, staged.action, staged.targetId, staged.operator, ts, hash)
        receipts.add(receipt)
        stagedAction = null
        return DispatchOutcome(
            ok = true,
            code = "EXECUTED",
            message = "Executed ${staged.action} on ${staged.targetId} (now v${next.version}). Minted receipt $id.",
            receipt = receipt,
        )
    }

    fun cancel(): DispatchOutcome {
        val staged = stagedAction ?: return DispatchOutcome(false, "NOTHING_STAGED", "Nothing staged.")
        stagedAction = null
        return DispatchOutcome(true, "CANCELLED", "Cancelled staged ${staged.action} on ${staged.targetId} (${staged.id}).")
    }

    /**
     * Simulates an incoming telemetry update (useful for testing optimistic
     * concurrency conflicts and SLO-breach transitions).
     */
    fun updateErrorRate(targetId: String, newErrorRatePct: Double): DispatchOutcome {
        val idx = services.indexOfFirst { it.id == targetId }
        if (idx < 0) return DispatchOutcome(false, "UNKNOWN_SERVICE", "Unknown service: $targetId")
        val cur = services[idx]
        val clamped = newErrorRatePct.coerceIn(0.0, 100.0)
        val nextStatus = when {
            cur.status == "paused" -> "paused"
            clamped > cur.maxErrorRatePct -> "degraded"
            else -> "healthy"
        }
        val updated = cur.copy(status = nextStatus, errorRatePct = clamped, version = cur.version + 1)
        services[idx] = updated
        return DispatchOutcome(
            ok = true,
            code = "TELEMETRY_UPDATED",
            message = "Updated $targetId to ${updated.errorRatePct}% (${updated.status.uppercase()}, v${updated.version}).",
        )
    }

    fun verifyChainDetailed(): AuditChainReport {
        var prev = GENESIS_HASH
        receipts.forEachIndexed { index, r ->
            if (r.prevHash != prev) {
                return AuditChainReport(
                    valid = false,
                    length = receipts.size,
                    brokenIndex = index,
                    reason = "PREV_HASH_MISMATCH at index $index (${r.receiptId})",
                )
            }
            val expected = sha256(r.canonicalPayload())
            if (r.hash != expected) {
                return AuditChainReport(
                    valid = false,
                    length = receipts.size,
                    brokenIndex = index,
                    reason = "HASH_MISMATCH at index $index (${r.receiptId})",
                )
            }
            prev = r.hash
        }
        return AuditChainReport(valid = true, length = receipts.size)
    }

    fun verifyChain(): Boolean = verifyChainDetailed().valid

    fun exportReceiptsJson(): String {
        val report = verifyChainDetailed()
        val items = receipts.joinToString(",") { it.toJson() }
        return """{"schema":"pico-spatial-dispatch/v1","genesisHash":"$GENESIS_HASH","valid":${report.valid},"length":${report.length},"receipts":[$items]}"""
    }
}

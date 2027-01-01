package dev.lekh.picodispatch.core

/**
 * Runnable JVM demo showing policy gating, optimistic concurrency checks,
 * SHA-256 hash-chain receipts, and tamper detection without requiring a headset.
 */
fun main() {
    val engine = SpatialDispatchEngine()
    println("=== PICO Spatial Dispatch CLI Demo ===")

    fun show(label: String, outcome: DispatchOutcome) {
        println("[$label] ${outcome.code}: ${outcome.message}")
    }

    show("1. Blocked rollback", engine.stage("rollback", "auth-gateway"))
    show("2. Stage degraded rollback", engine.stage("rollback", "payments-api", operator = "sre-lead"))
    show("3. Confirm execute", engine.confirm())
    show("4. Stage pause", engine.stage("pause", "email-worker", operator = "sre-lead"))
    show("5. Concurrent telemetry update", engine.updateErrorRate("email-worker", 4.1))
    show("6. Confirm stale stage", engine.confirm())
    show("7. Re-stage rollback", engine.stage("rollback", "email-worker", operator = "sre-lead"))
    show("8. Confirm rollback", engine.confirm())

    println("Chain verification: ${engine.verifyChainDetailed()}")
    println(engine.exportReceiptsJson())
}

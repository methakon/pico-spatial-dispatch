package dev.lekh.picodispatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import dev.lekh.picodispatch.core.SpatialDispatchEngine

/**
 * Interactive 3-panel Planar PICO OS 6 Spatial UI command board backed by `:core`.
 * Uses exclusively verified PICO Spatial UI Design System widgets so it builds
 * cleanly against `com.pico.spatial:bom:6.0.0` with no excluded Compose artifacts.
 */
@Composable
fun DispatchCommandBoard(
    engine: SpatialDispatchEngine,
    modifier: Modifier = Modifier,
) {
    var revision by remember { mutableIntStateOf(0) }
    var statusCode by remember { mutableStateOf("IDLE") }
    var statusMessage by remember { mutableStateOf("Select a service action on Panel 01 to stage.") }

    val services = remember(revision) { engine.services.toList() }
    val staged = remember(revision) { engine.stagedAction }
    val receipts = remember(revision) { engine.receipts.toList() }
    val chainReport = remember(revision) { engine.verifyChainDetailed() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "PICO Spatial Dispatch",
                    style = PicoTheme.typography.displayLarge,
                )
                Text(
                    text = "Policy-gated ops · optimistic concurrency · SHA-256 receipts",
                    style = PicoTheme.typography.bodyMedium,
                    color = PicoTheme.colorScheme.labelSecondary,
                )
            }
            Text(
                text = if (chainReport.valid) {
                    "SHA-256 Chain: VALID (${chainReport.length})"
                } else {
                    "CHAIN BROKEN: idx ${chainReport.brokenIndex}"
                },
                style = PicoTheme.typography.bodyMedium,
                color = if (chainReport.valid) {
                    PicoTheme.colorScheme.labelSecondary
                } else {
                    PicoTheme.colorScheme.error
                },
            )
        }

        // Three-panel command stage
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Panel 01: Telemetry & policy-gated triggers
            Column(
                modifier = Modifier.weight(1.2f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "PANEL 01 · SERVICE TELEMETRY",
                    style = PicoTheme.typography.bodyMedium,
                    color = PicoTheme.colorScheme.labelSecondary,
                )
                services.forEach { svc ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${svc.id} · ${svc.status.uppercase()} · v${svc.version} (${svc.errorRatePct}% / max ${svc.maxErrorRatePct}%)",
                            style = PicoTheme.typography.bodyMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val out = engine.stage("rollback", svc.id)
                                statusCode = out.code
                                statusMessage = out.message
                                revision++
                            }) {
                                Text(text = "Stage Rollback")
                            }
                            val nextAction = if (svc.status == "paused") "resume" else "pause"
                            val nextLabel = if (svc.status == "paused") "Resume" else "Pause"
                            Button(onClick = {
                                val out = engine.stage(nextAction, svc.id)
                                statusCode = out.code
                                statusMessage = out.message
                                revision++
                            }) {
                                Text(text = nextLabel)
                            }
                            Button(onClick = {
                                val spike = maxOf(svc.maxErrorRatePct + 2.4, svc.errorRatePct + 2.0)
                                val out = engine.updateErrorRate(svc.id, spike)
                                statusCode = out.code
                                statusMessage = out.message
                                revision++
                            }) {
                                Text(text = "Inject Spike")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            // Panel 02: Policy gate & two-step confirmation
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "PANEL 02 · POLICY GATE ($statusCode)",
                    style = PicoTheme.typography.bodyMedium,
                    color = PicoTheme.colorScheme.labelSecondary,
                )
                Text(
                    text = statusMessage,
                    style = PicoTheme.typography.bodyMedium,
                )
                if (staged != null) {
                    Text(
                        text = "id=${staged.id} | ${staged.action} ${staged.targetId} | expectedVersion=v${staged.expectedVersion}",
                        style = PicoTheme.typography.bodyMedium,
                        color = PicoTheme.colorScheme.labelSecondary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = staged != null,
                        onClick = {
                            val out = engine.confirm()
                            statusCode = out.code
                            statusMessage = out.message
                            revision++
                        },
                    ) {
                        Text(text = "Confirm Execute")
                    }
                    Button(
                        enabled = staged != null,
                        onClick = {
                            val out = engine.cancel()
                            statusCode = out.code
                            statusMessage = out.message
                            revision++
                        },
                    ) {
                        Text(text = "Cancel")
                    }
                }
                Button(
                    enabled = staged != null,
                    onClick = {
                        val target = staged?.targetId ?: return@Button
                        val cur = services.firstOrNull { it.id == target } ?: return@Button
                        engine.updateErrorRate(target, cur.errorRatePct + 0.5)
                        statusCode = "CONCURRENT_WRITE"
                        statusMessage = "Concurrent telemetry bumped $target to v${cur.version + 1}. Tap Confirm Execute to test STALE_VERSION."
                        revision++
                    },
                ) {
                    Text(text = "Simulate Stale Conflict")
                }
            }

            // Panel 03: Hash-chained audit receipts & tamper verifier
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "PANEL 03 · AUDIT RECEIPTS (${receipts.size})",
                    style = PicoTheme.typography.bodyMedium,
                    color = PicoTheme.colorScheme.labelSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val r = engine.verifyChainDetailed()
                        statusCode = if (r.valid) "VERIFIED" else "TAMPERED"
                        statusMessage = if (r.valid) {
                            "Chain verified: ${r.length} receipt(s) intact."
                        } else {
                            "Verification failed: ${r.reason}"
                        }
                        revision++
                    }) {
                        Text(text = "Verify Chain")
                    }
                    Button(
                        enabled = receipts.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PicoTheme.colorScheme.error,
                            contentColor = PicoTheme.colorScheme.labelPrimaryLight,
                        ),
                        onClick = {
                            val idx = engine.receipts.lastIndex
                            if (idx >= 0) {
                                engine.receipts[idx] = engine.receipts[idx].copy(targetId = "tampered-service")
                                val r = engine.verifyChainDetailed()
                                statusCode = "TAMPERED"
                                statusMessage = "Mutated receipt #$idx. Detected: ${r.reason}"
                                revision++
                            }
                        },
                    ) {
                        Text(text = "Tamper Test")
                    }
                }
                if (receipts.isEmpty()) {
                    Text(
                        text = "No confirmed receipts yet.",
                        style = PicoTheme.typography.bodyMedium,
                        color = PicoTheme.colorScheme.labelSecondary,
                    )
                } else {
                    receipts.forEachIndexed { idx, r ->
                        val broken = !chainReport.valid && chainReport.brokenIndex == idx
                        Text(
                            text = "#$idx ${r.receiptId} · ${r.action} ${r.targetId} · ${r.hash.take(14)}…" + if (broken) " [BROKEN]" else "",
                            style = PicoTheme.typography.bodyMedium,
                            color = if (broken) PicoTheme.colorScheme.error else PicoTheme.colorScheme.labelSecondary,
                        )
                    }
                }
            }
        }
    }
}

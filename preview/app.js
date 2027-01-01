import { SpatialDispatchEngine } from "./engine.js";

const $ = (id) => document.getElementById(id);
let engine = new SpatialDispatchEngine();
let lastOutcome = { code: "IDLE", message: "Select a service action on Panel 01 to stage.", tone: "" };

function operatorName() {
  return $("operatorInput").value.trim() || "sre-lead";
}

function setOutcome(outcome) {
  let tone = "";
  if (["POLICY_BLOCKED", "STALE_VERSION", "UNKNOWN_SERVICE", "UNKNOWN_ACTION", "TAMPERED"].includes(outcome.code)) tone = "blocked";
  else if (["EXECUTED", "VERIFIED"].includes(outcome.code)) tone = "ok";
  lastOutcome = { code: outcome.code || "IDLE", message: outcome.message, tone };
}

async function render() {
  const report = await engine.verifyChainDetailed();
  const degraded = engine.services.filter((s) => s.status === "degraded").length;
  const paused = engine.services.filter((s) => s.status === "paused").length;

  $("kpiTotal").textContent = String(engine.services.length);
  $("kpiDegraded").textContent = String(degraded);
  $("kpiPaused").textContent = String(paused);
  $("kpiReceipts").textContent = String(engine.receipts.length);

  const badge = $("chainBadge");
  if (report.valid) {
    badge.className = "badge";
    badge.textContent = `SHA-256 Chain: VALID (${report.length})`;
  } else {
    badge.className = "badge broken";
    badge.textContent = `CHAIN BROKEN: idx ${report.brokenIndex}`;
  }

  $("serviceCards").innerHTML = engine.services
    .map((s) => {
      const pct = Math.min(100, Math.round((s.errorRatePct / Math.max(s.maxErrorRatePct * 2, 1)) * 100));
      const breach = s.errorRatePct > s.maxErrorRatePct;
      const fillCls = s.status === "paused" ? "paused" : breach ? "breach" : "";
      const toggleLabel = s.status === "paused" ? "Resume" : "Pause";
      const toggleAction = s.status === "paused" ? "resume" : "pause";
      return `<article class="svc ${s.status}">
        <div class="svc-top">
          <div class="svc-title"><span class="dot"></span><strong>${s.id}</strong></div>
          <span class="svc-meta">${s.status.toUpperCase()} &middot; v${s.version}</span>
        </div>
        <div class="svc-meta">err ${s.errorRatePct}% / max ${s.maxErrorRatePct}% &middot; owner: ${s.owner}</div>
        <div class="slo-bar"><div class="slo-fill ${fillCls}" style="width:${pct}%"></div></div>
        <div class="svc-actions">
          <button data-action="rollback" data-id="${s.id}" type="button">Stage Rollback</button>
          <button data-action="${toggleAction}" data-id="${s.id}" class="sec" type="button">${toggleLabel}</button>
          <button data-spike="${s.id}" class="ghost" type="button">Inject Spike</button>
        </div>
      </article>`;
    })
    .join("");

  document.querySelectorAll("[data-action]").forEach((btn) => {
    btn.onclick = () => {
      const out = engine.stage(btn.dataset.action, btn.dataset.id, operatorName());
      setOutcome(out);
      render();
    };
  });

  document.querySelectorAll("[data-spike]").forEach((btn) => {
    btn.onclick = () => {
      const svc = engine.services.find((s) => s.id === btn.dataset.spike);
      if (!svc) return;
      const spiked = Math.max(svc.maxErrorRatePct + 2.4, svc.errorRatePct + 2.0);
      const out = engine.updateErrorRate(svc.id, spiked);
      setOutcome(out);
      render();
    };
  });

  const codeTag = $("gateCode");
  codeTag.textContent = lastOutcome.code;
  codeTag.className = `code-tag ${lastOutcome.tone === "blocked" ? "err" : lastOutcome.tone === "ok" ? "ok" : ""}`;

  const gateBox = $("gateState");
  gateBox.textContent = lastOutcome.message;
  gateBox.className = `gate-box ${lastOutcome.tone}`;

  const staged = engine.stagedAction;
  const stagedMeta = $("stagedMeta");
  if (staged) {
    stagedMeta.hidden = false;
    stagedMeta.textContent = `id=${staged.id} | action=${staged.action} | target=${staged.targetId} | op=${staged.operator} | expectedVersion=v${staged.expectedVersion} | reason=${staged.reason}`;
  } else {
    stagedMeta.hidden = true;
  }

  $("btnConfirm").disabled = !staged;
  $("btnCancel").disabled = !staged;
  $("btnConflict").disabled = !staged;
  $("btnTamper").disabled = engine.receipts.length === 0;

  $("eventLog").innerHTML = engine.events.length
    ? engine.events
        .slice(0, 6)
        .map((e) => `<li><span class="ev-code">${e.code}</span> ${e.message}</li>`)
        .join("")
    : `<li class="empty">No policy events yet.</li>`;

  $("receiptList").innerHTML = engine.receipts.length
    ? engine.receipts
        .map((r, i) => {
          const isBroken = !report.valid && report.brokenIndex === i;
          return `<li class="${isBroken ? "broken" : ""}">
            <strong>#${i} ${r.receiptId}</strong> &middot; ${r.action} <code>${r.targetId}</code> &middot; op:${r.operator}<br/>
            <span class="hash">prev: ${r.prevHash.slice(0, 14)}…</span><br/>
            <span class="hash">hash: ${r.hash.slice(0, 22)}…</span>
          </li>`;
        })
        .join("")
    : `<li class="empty">No confirmed receipts yet.</li>`;
}

$("btnConfirm").onclick = async () => {
  setOutcome(await engine.confirm());
  render();
};

$("btnCancel").onclick = () => {
  setOutcome(engine.cancel());
  render();
};

$("btnConflict").onclick = () => {
  if (!engine.stagedAction) return;
  const target = engine.stagedAction.targetId;
  const svc = engine.services.find((s) => s.id === target);
  if (!svc) return;
  engine.updateErrorRate(target, svc.errorRatePct + 0.5);
  setOutcome({
    code: "CONCURRENT_WRITE",
    message: `Concurrent telemetry bumped ${target} to v${svc.version + 1}. Click Confirm Execute to watch optimistic concurrency block it.`,
  });
  render();
};

$("btnVerify").onclick = async () => {
  const report = await engine.verifyChainDetailed();
  setOutcome({
    code: report.valid ? "VERIFIED" : "TAMPERED",
    message: report.valid
      ? `Chain verified: ${report.length} receipt(s) intact from genesis.`
      : `Verification failed: ${report.reason}.`,
  });
  render();
};

$("btnTamper").onclick = async () => {
  if (!engine.receipts.length) return;
  const targetIdx = engine.receipts.length - 1;
  engine.receipts[targetIdx].targetId = "tampered-service";
  const report = await engine.verifyChainDetailed();
  setOutcome({
    code: "TAMPERED",
    message: `Mutated receipt #${targetIdx}. Verifier detected: ${report.reason}.`,
  });
  render();
};

$("btnExport").onclick = async () => {
  const json = await engine.exportReceiptsJson();
  const blob = new Blob([json], { type: "application/json" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = "pico-spatial-dispatch-receipts.json";
  a.click();
  URL.revokeObjectURL(url);
  setOutcome({ code: "EXPORTED", message: `Exported ${engine.receipts.length} receipt(s) as JSON (pico-spatial-dispatch/v1).` });
  render();
};

$("btnReset").onclick = () => {
  engine = new SpatialDispatchEngine();
  lastOutcome = { code: "IDLE", message: "Board reset. Select a service action on Panel 01 to stage.", tone: "" };
  render();
};

document.addEventListener("keydown", async (e) => {
  if (document.activeElement === $("operatorInput")) return;
  if (e.key === "Enter" && engine.stagedAction) {
    setOutcome(await engine.confirm());
    render();
  } else if (e.key === "Escape" && engine.stagedAction) {
    setOutcome(engine.cancel());
    render();
  }
});

render();

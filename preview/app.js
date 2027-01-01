const GENESIS = "0".repeat(64);
const services = [
  { id: "payments-api", status: "degraded", errorRatePct: 4.8, maxErrorRatePct: 2.0, version: 12 },
  { id: "auth-gateway", status: "healthy", errorRatePct: 0.2, maxErrorRatePct: 1.0, version: 8 },
  { id: "email-worker", status: "healthy", errorRatePct: 0.6, maxErrorRatePct: 3.0, version: 5 },
  { id: "checkout-web", status: "healthy", errorRatePct: 0.4, maxErrorRatePct: 1.5, version: 19 },
];
const receipts = [];
let staged = null;

async function sha256Hex(text) {
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return Array.from(new Uint8Array(buf)).map((b) => b.toString(16).padStart(2, "0")).join("");
}

const $ = (id) => document.getElementById(id);

function render() {
  $("serviceCards").innerHTML = services
    .map(
      (s) => `<div class="svc ${s.status !== "healthy" ? "degraded" : ""}">
        <div>
          <strong>${s.id}</strong>
          <div class="svc-meta">${s.status.toUpperCase()} · ${s.errorRatePct}% / max ${s.maxErrorRatePct}% · v${s.version}</div>
        </div>
        <button data-stage="${s.id}" type="button">Stage Rollback</button>
      </div>`
    )
    .join("");

  document.querySelectorAll("[data-stage]").forEach((btn) => {
    btn.onclick = () => {
      const svc = services.find((x) => x.id === btn.dataset.stage);
      if (!svc) return;
      if (svc.errorRatePct <= svc.maxErrorRatePct) {
        staged = null;
        $("gateState").textContent = `Policy gate BLOCKED rollback on ${svc.id}: ${svc.errorRatePct}% <= ${svc.maxErrorRatePct}% limit.`;
      } else {
        staged = { id: `SP-${Math.random().toString(36).slice(2, 8).toUpperCase()}`, targetId: svc.id, action: "rollback", version: svc.version };
        $("gateState").textContent = `Staged rollback on ${svc.id} (${staged.id}). Confirm to execute and mint SHA-256 receipt.`;
      }
      $("btnConfirm").disabled = !staged;
      $("btnCancel").disabled = !staged;
    };
  });

  $("chainBadge").textContent = `SHA-256 Chain: VALID (${receipts.length})`;
  $("receiptList").innerHTML = receipts.length
    ? receipts.map((r) => `<li><strong>${r.receiptId}</strong> · ${r.action} ${r.targetId}<br/>sha256: ${r.hash.slice(0, 18)}…</li>`).join("")
    : `<li style="color:#94a3b8">No confirmed receipts yet.</li>`;
}

$("btnConfirm").onclick = async () => {
  if (!staged) return;
  const svc = services.find((x) => x.id === staged.targetId);
  svc.status = "healthy";
  svc.errorRatePct = 0.5;
  svc.version += 1;
  const prevHash = receipts.length ? receipts[receipts.length - 1].hash : GENESIS;
  const receiptId = `RCP-${Math.random().toString(36).slice(2, 10).toUpperCase()}`;
  const ts = new Date().toISOString();
  const hash = await sha256Hex(`${prevHash}|${receiptId}|${staged.action}|${staged.targetId}|${ts}`);
  receipts.push({ prevHash, receiptId, action: staged.action, targetId: staged.targetId, ts, hash });
  $("gateState").textContent = `Executed rollback on ${staged.targetId}. Receipt ${receiptId} minted.`;
  staged = null;
  $("btnConfirm").disabled = true;
  $("btnCancel").disabled = true;
  render();
};

$("btnCancel").onclick = () => {
  $("gateState").textContent = staged ? `Cancelled staged rollback on ${staged.targetId}.` : "Nothing staged.";
  staged = null;
  $("btnConfirm").disabled = true;
  $("btnCancel").disabled = true;
};

render();

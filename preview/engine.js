export const GENESIS_HASH = "0".repeat(64);

export function defaultServices() {
  return [
    { id: "payments-api", status: "degraded", errorRatePct: 4.8, maxErrorRatePct: 2.0, version: 12, owner: "checkout-sre" },
    { id: "auth-gateway", status: "healthy", errorRatePct: 0.2, maxErrorRatePct: 1.0, version: 8, owner: "identity" },
    { id: "email-worker", status: "healthy", errorRatePct: 0.6, maxErrorRatePct: 3.0, version: 5, owner: "comms" },
    { id: "checkout-web", status: "healthy", errorRatePct: 0.4, maxErrorRatePct: 1.5, version: 19, owner: "storefront" },
  ];
}

export function canonicalPayload(prevHash, receiptId, action, targetId, operator, ts) {
  return `${prevHash}|${receiptId}|${action}|${targetId}|${operator}|${ts}`;
}

export async function sha256Hex(text) {
  const buf = await globalThis.crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return Array.from(new Uint8Array(buf)).map((b) => b.toString(16).padStart(2, "0")).join("");
}

function defaultId(prefix) {
  return `${prefix}-${Math.random().toString(36).slice(2, 10).toUpperCase().padEnd(8, "0")}`;
}

export class SpatialDispatchEngine {
  constructor({
    clock = () => new Date().toISOString(),
    idGenerator = defaultId,
  } = {}) {
    this.clock = clock;
    this.idGenerator = idGenerator;
    this.services = defaultServices();
    this.receipts = [];
    this.stagedAction = null;
    this.events = [];
  }

  _log(code, message) {
    this.events.unshift({ ts: this.clock(), code, message });
    if (this.events.length > 20) this.events.pop();
  }

  stage(rawAction, targetId, operator = "oncall-lead") {
    const action = String(rawAction || "").trim().toLowerCase();
    if (!["rollback", "pause", "resume"].includes(action)) {
      const msg = `Unsupported action: ${rawAction}`;
      this._log("UNKNOWN_ACTION", msg);
      return { ok: false, code: "UNKNOWN_ACTION", message: msg };
    }
    const node = this.services.find((s) => s.id === targetId);
    if (!node) {
      const msg = `Unknown service: ${targetId}`;
      this._log("UNKNOWN_SERVICE", msg);
      return { ok: false, code: "UNKNOWN_SERVICE", message: msg };
    }

    let reason = "";
    if (action === "rollback") {
      if (node.errorRatePct <= node.maxErrorRatePct) {
        const msg = `Policy gate blocked rollback on ${targetId} (${node.errorRatePct}% <= ${node.maxErrorRatePct}% SLO limit).`;
        this._log("POLICY_BLOCKED", msg);
        return { ok: false, code: "POLICY_BLOCKED", message: msg };
      }
      reason = `SLO breached (${node.errorRatePct}% > ${node.maxErrorRatePct}%)`;
    } else if (action === "pause") {
      if (node.status === "paused") {
        const msg = `Policy gate blocked pause: ${targetId} is already paused.`;
        this._log("POLICY_BLOCKED", msg);
        return { ok: false, code: "POLICY_BLOCKED", message: msg };
      }
      reason = "Operator-requested traffic freeze";
    } else if (action === "resume") {
      if (node.status !== "paused") {
        const msg = `Policy gate blocked resume: ${targetId} is not paused.`;
        this._log("POLICY_BLOCKED", msg);
        return { ok: false, code: "POLICY_BLOCKED", message: msg };
      }
      reason = "Restore paused service traffic";
    }

    this.stagedAction = {
      id: this.idGenerator("SP"),
      action,
      targetId,
      operator: String(operator || "").trim() || "oncall-lead",
      expectedVersion: node.version,
      reason,
      stagedAt: this.clock(),
    };
    const msg = `Staged ${action} on ${targetId} (${this.stagedAction.id}, v${node.version}). Confirm on Panel 02 to execute.`;
    this._log("STAGED", msg);
    return { ok: true, code: "STAGED", message: msg, staged: this.stagedAction };
  }

  async confirm() {
    const staged = this.stagedAction;
    if (!staged) {
      return { ok: false, code: "NOTHING_STAGED", message: "No action staged." };
    }
    const idx = this.services.findIndex((s) => s.id === staged.targetId);
    if (idx < 0) {
      this.stagedAction = null;
      const msg = `Target service ${staged.targetId} no longer exists.`;
      this._log("UNKNOWN_SERVICE", msg);
      return { ok: false, code: "UNKNOWN_SERVICE", message: msg };
    }
    const current = this.services[idx];
    if (current.version !== staged.expectedVersion) {
      this.stagedAction = null;
      const msg = `Optimistic concurrency conflict on ${staged.targetId}: expected v${staged.expectedVersion}, found v${current.version}. Re-stage.`;
      this._log("STALE_VERSION", msg);
      return { ok: false, code: "STALE_VERSION", message: msg };
    }

    if (staged.action === "rollback") {
      this.services[idx] = { ...current, status: "healthy", errorRatePct: 0.5, version: current.version + 1 };
    } else if (staged.action === "pause") {
      this.services[idx] = { ...current, status: "paused", version: current.version + 1 };
    } else if (staged.action === "resume") {
      const nextStatus = current.errorRatePct > current.maxErrorRatePct ? "degraded" : "healthy";
      this.services[idx] = { ...current, status: nextStatus, version: current.version + 1 };
    }

    const prevHash = this.receipts.length ? this.receipts[this.receipts.length - 1].hash : GENESIS_HASH;
    const receiptId = this.idGenerator("RCP");
    const ts = this.clock();
    const payload = canonicalPayload(prevHash, receiptId, staged.action, staged.targetId, staged.operator, ts);
    const hash = await sha256Hex(payload);
    const receipt = { prevHash, receiptId, action: staged.action, targetId: staged.targetId, operator: staged.operator, ts, hash };
    this.receipts.push(receipt);
    this.stagedAction = null;

    const updated = this.services[idx];
    const msg = `Executed ${staged.action} on ${staged.targetId} (now v${updated.version}). Minted receipt ${receiptId}.`;
    this._log("EXECUTED", msg);
    return { ok: true, code: "EXECUTED", message: msg, receipt };
  }

  cancel() {
    if (!this.stagedAction) {
      return { ok: false, code: "NOTHING_STAGED", message: "Nothing staged." };
    }
    const s = this.stagedAction;
    this.stagedAction = null;
    const msg = `Cancelled staged ${s.action} on ${s.targetId} (${s.id}).`;
    this._log("CANCELLED", msg);
    return { ok: true, code: "CANCELLED", message: msg };
  }

  updateErrorRate(targetId, newErrorRatePct) {
    const idx = this.services.findIndex((s) => s.id === targetId);
    if (idx < 0) {
      const msg = `Unknown service: ${targetId}`;
      this._log("UNKNOWN_SERVICE", msg);
      return { ok: false, code: "UNKNOWN_SERVICE", message: msg };
    }
    const cur = this.services[idx];
    const clamped = Math.max(0, Math.min(100, Number(newErrorRatePct)));
    const nextStatus = cur.status === "paused"
      ? "paused"
      : clamped > cur.maxErrorRatePct
        ? "degraded"
        : "healthy";
    const updated = { ...cur, status: nextStatus, errorRatePct: Number(clamped.toFixed(1)), version: cur.version + 1 };
    this.services[idx] = updated;
    const msg = `Updated ${targetId} to ${updated.errorRatePct}% (${updated.status.toUpperCase()}, v${updated.version}).`;
    this._log("TELEMETRY_UPDATED", msg);
    return { ok: true, code: "TELEMETRY_UPDATED", message: msg, service: updated };
  }

  async verifyChainDetailed() {
    let prev = GENESIS_HASH;
    for (let i = 0; i < this.receipts.length; i++) {
      const r = this.receipts[i];
      if (r.prevHash !== prev) {
        return {
          valid: false,
          length: this.receipts.length,
          brokenIndex: i,
          reason: `PREV_HASH_MISMATCH at index ${i} (${r.receiptId})`,
        };
      }
      const expected = await sha256Hex(canonicalPayload(r.prevHash, r.receiptId, r.action, r.targetId, r.operator, r.ts));
      if (r.hash !== expected) {
        return {
          valid: false,
          length: this.receipts.length,
          brokenIndex: i,
          reason: `HASH_MISMATCH at index ${i} (${r.receiptId})`,
        };
      }
      prev = r.hash;
    }
    return { valid: true, length: this.receipts.length, brokenIndex: null, reason: "OK" };
  }

  async exportReceiptsJson() {
    const report = await this.verifyChainDetailed();
    return JSON.stringify(
      {
        schema: "pico-spatial-dispatch/v1",
        genesisHash: GENESIS_HASH,
        valid: report.valid,
        length: report.length,
        receipts: this.receipts,
      },
      null,
      2
    );
  }
}

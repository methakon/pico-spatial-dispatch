import test from "node:test";
import assert from "node:assert/strict";
import { GENESIS_HASH, SpatialDispatchEngine, canonicalPayload, sha256Hex } from "./engine.js";
import { verifyEnvelope } from "./verify-receipts.mjs";

function fixedEngine() {
  let n = 0;
  return new SpatialDispatchEngine({
    clock: () => `2027-01-02T00:00:0${n++}Z`,
    idGenerator: (prefix) => `${prefix}-000${n}`,
  });
}

test("blocks rollback on healthy service", () => {
  const engine = fixedEngine();
  const res = engine.stage("rollback", "auth-gateway");
  assert.equal(res.ok, false);
  assert.equal(res.code, "POLICY_BLOCKED");
  assert.equal(engine.stagedAction, null);
});

test("rejects unknown service and action", () => {
  const engine = fixedEngine();
  assert.equal(engine.stage("rollback", "missing").code, "UNKNOWN_SERVICE");
  assert.equal(engine.stage("nuke", "payments-api").code, "UNKNOWN_ACTION");
});

test("stages, confirms, and matches canonical Kotlin SHA-256 hash", async () => {
  const engine = fixedEngine();
  const staged = engine.stage("rollback", "payments-api", "oncall-a");
  assert.equal(staged.ok, true);
  assert.equal(staged.code, "STAGED");

  const done = await engine.confirm();
  assert.equal(done.ok, true);
  assert.equal(done.code, "EXECUTED");

  const r = done.receipt;
  const expected = await sha256Hex(canonicalPayload(GENESIS_HASH, r.receiptId, "rollback", "payments-api", "oncall-a", r.ts));
  assert.equal(r.hash, expected);
  assert.equal((await engine.verifyChainDetailed()).valid, true);
});

test("enforces optimistic concurrency on stale version", async () => {
  const engine = fixedEngine();
  assert.equal(engine.stage("pause", "auth-gateway").ok, true);
  engine.updateErrorRate("auth-gateway", 3.4);
  const conflict = await engine.confirm();
  assert.equal(conflict.ok, false);
  assert.equal(conflict.code, "STALE_VERSION");
  assert.equal(engine.receipts.length, 0);
});

test("pause and resume respect policy gate", async () => {
  const engine = fixedEngine();
  assert.equal(engine.stage("resume", "auth-gateway").code, "POLICY_BLOCKED");
  assert.equal(engine.stage("pause", "auth-gateway").ok, true);
  assert.equal((await engine.confirm()).ok, true);
  assert.equal(engine.stage("pause", "auth-gateway").code, "POLICY_BLOCKED");
  assert.equal(engine.stage("resume", "auth-gateway").ok, true);
  assert.equal((await engine.confirm()).ok, true);
  assert.equal(engine.services.find((s) => s.id === "auth-gateway").status, "healthy");
});

test("detects HASH_MISMATCH and PREV_HASH_MISMATCH with exact index", async () => {
  const engine = fixedEngine();
  engine.stage("rollback", "payments-api");
  await engine.confirm();
  engine.stage("pause", "email-worker");
  await engine.confirm();

  const orig = { ...engine.receipts[1] };
  engine.receipts[1] = { ...orig, targetId: "auth-gateway" };
  const hashRes = await engine.verifyChainDetailed();
  assert.equal(hashRes.valid, false);
  assert.equal(hashRes.brokenIndex, 1);
  assert.match(hashRes.reason, /^HASH_MISMATCH/);

  engine.receipts[1] = { ...orig, prevHash: "f".repeat(64) };
  const prevRes = await engine.verifyChainDetailed();
  assert.equal(prevRes.valid, false);
  assert.equal(prevRes.brokenIndex, 1);
  assert.match(prevRes.reason, /^PREV_HASH_MISMATCH/);
});

test("exports valid v1 JSON envelope", async () => {
  const engine = fixedEngine();
  engine.stage("rollback", "payments-api", "alice");
  await engine.confirm();
  const parsed = JSON.parse(await engine.exportReceiptsJson());
  assert.equal(parsed.schema, "pico-spatial-dispatch/v1");
  assert.equal(parsed.valid, true);
  assert.equal(parsed.length, 1);
  assert.equal(parsed.receipts[0].operator, "alice");
});

test("offline verifier validates intact envelopes and rejects tampered ones", async () => {
  const engine = fixedEngine();
  engine.stage("rollback", "payments-api", "alice");
  await engine.confirm();
  const envelope = JSON.parse(await engine.exportReceiptsJson());

  const ok = await verifyEnvelope(envelope);
  assert.equal(ok.valid, true);
  assert.equal(ok.length, 1);

  const badSchema = await verifyEnvelope({ ...envelope, schema: "wrong/v0" });
  assert.equal(badSchema.valid, false);
  assert.match(badSchema.reason, /^UNSUPPORTED_SCHEMA/);

  const badHash = {
    ...envelope,
    receipts: [{ ...envelope.receipts[0], operator: "mallory" }],
  };
  const tampered = await verifyEnvelope(badHash);
  assert.equal(tampered.valid, false);
  assert.equal(tampered.brokenIndex, 0);
  assert.match(tampered.reason, /^HASH_MISMATCH/);
});

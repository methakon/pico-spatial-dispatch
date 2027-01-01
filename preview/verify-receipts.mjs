#!/usr/bin/env node
import { readFile } from "node:fs/promises";
import { GENESIS_HASH, canonicalPayload, sha256Hex } from "./engine.js";

/**
 * Offline verifier for JSON envelopes exported by PICO Spatial Dispatch
 * (`schema: "pico-spatial-dispatch/v1"`).
 */
export async function verifyEnvelope(envelope) {
  if (!envelope || typeof envelope !== "object") {
    return { valid: false, length: 0, brokenIndex: null, reason: "INVALID_ENVELOPE" };
  }
  if (envelope.schema !== "pico-spatial-dispatch/v1") {
    return { valid: false, length: 0, brokenIndex: null, reason: `UNSUPPORTED_SCHEMA: ${envelope.schema}` };
  }
  if (envelope.genesisHash !== GENESIS_HASH) {
    return { valid: false, length: 0, brokenIndex: null, reason: "GENESIS_HASH_MISMATCH" };
  }
  if (!Array.isArray(envelope.receipts)) {
    return { valid: false, length: 0, brokenIndex: null, reason: "MISSING_RECEIPTS_ARRAY" };
  }

  let prev = GENESIS_HASH;
  for (let i = 0; i < envelope.receipts.length; i++) {
    const r = envelope.receipts[i];
    if (!r || r.prevHash !== prev) {
      return {
        valid: false,
        length: envelope.receipts.length,
        brokenIndex: i,
        reason: `PREV_HASH_MISMATCH at index ${i} (${r?.receiptId ?? "unknown"})`,
      };
    }
    const expected = await sha256Hex(
      canonicalPayload(r.prevHash, r.receiptId, r.action, r.targetId, r.operator, r.ts)
    );
    if (r.hash !== expected) {
      return {
        valid: false,
        length: envelope.receipts.length,
        brokenIndex: i,
        reason: `HASH_MISMATCH at index ${i} (${r.receiptId})`,
      };
    }
    prev = r.hash;
  }

  return { valid: true, length: envelope.receipts.length, brokenIndex: null, reason: "OK" };
}

async function main() {
  const filePath = process.argv[2];
  if (!filePath) {
    console.error("Usage: node preview/verify-receipts.mjs <receipts.json>");
    process.exit(2);
  }
  const raw = await readFile(filePath, "utf8");
  const result = await verifyEnvelope(JSON.parse(raw));
  console.log(JSON.stringify(result, null, 2));
  process.exit(result.valid ? 0 : 1);
}

if (import.meta.url === `file://${process.argv[1]}`) {
  main().catch((err) => {
    console.error(err.message);
    process.exit(1);
  });
}

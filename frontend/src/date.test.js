import test from "node:test";
import assert from "node:assert/strict";
import { formatLocalDate, shiftIsoDate } from "./date.js";

test("formats a Date using local calendar fields", () => {
  assert.equal(formatLocalDate(new Date(2026, 6, 12, 23, 59, 59)), "2026-07-12");
});

test("subtracts 549 calendar days without timezone drift", () => {
  assert.equal(shiftIsoDate("2026-07-10", -549), "2025-01-07");
});

test("preserves leap-day calendar arithmetic", () => {
  assert.equal(shiftIsoDate("2024-03-01", -1), "2024-02-29");
});

test("rejects an invalid ISO calendar date", () => {
  assert.throws(() => shiftIsoDate("2026-02-30", -1), /Invalid ISO date/);
});

import assert from "node:assert/strict";
import test from "node:test";
import {
  appendIncomingMessage,
  buildWebSocketUrl,
  mergeMessages,
  normalizeOnlineUserIds,
  sortMessagesChronologically,
} from "../src/lib/realtimePayloads.js";

test("builds the local Spring WebSocket URL from the API base URL", () => {
  assert.equal(
    buildWebSocketUrl("http://localhost:8080/api", "http://localhost:5173"),
    "ws://localhost:8080/ws",
  );
});

test("uses a secure WebSocket URL for HTTPS backends and relative production URLs", () => {
  assert.equal(
    buildWebSocketUrl("https://chat.example/api", "https://chat.example"),
    "wss://chat.example/ws",
  );
  assert.equal(
    buildWebSocketUrl("/api", "https://chat.example"),
    "wss://chat.example/ws",
  );
});

test("rejects non-HTTP API base URLs for WebSocket construction", () => {
  assert.throws(() => buildWebSocketUrl("javascript:alert(1)", "http://localhost:5173"), TypeError);
});

test("normalizes the backend presence snapshot into unique numeric IDs", () => {
  assert.deepEqual(normalizeOnlineUserIds(["17", "3", "17"]), [17, 3]);
  assert.deepEqual(normalizeOnlineUserIds([]), []);
  assert.throws(() => normalizeOnlineUserIds(["not-an-id"]), TypeError);
});

test("appends only new messages from the selected chat partner", () => {
  const existing = [{ id: 11, senderId: 3, text: "existing" }];
  const incoming = { id: 12, senderId: 3, text: "new" };
  const withIncoming = [...existing, incoming];

  assert.deepEqual(appendIncomingMessage(existing, incoming, 3), [...existing, incoming]);
  assert.equal(appendIncomingMessage(withIncoming, incoming, 3), withIncoming);
  assert.equal(appendIncomingMessage(existing, { ...incoming, senderId: 8 }, 3), existing);
});

test("merges messages without duplicates and keeps them chronologically ordered", () => {
  const existing = [{ id: 2, createdAt: "2025-01-02T00:00:00Z" }];
  const merged = mergeMessages(existing, [
    { id: 1, createdAt: "2025-01-01T00:00:00Z" },
    { id: 2, createdAt: "2025-01-02T00:00:00Z" },
  ]);
  assert.deepEqual(merged.map((message) => message.id), [1, 2]);
});

test("keeps valid timestamps chronological when invalid timestamps are interleaved", () => {
  const sorted = sortMessagesChronologically([
    { id: "jan-2", createdAt: "2025-01-02T00:00:00Z" },
    { id: "invalid", createdAt: "not-a-date" },
    { id: "missing" },
    { id: "jan-1", createdAt: "2025-01-01T00:00:00Z" },
  ]);
  assert.deepEqual(sorted.map((message) => message.id), ["jan-1", "jan-2", "invalid", "missing"]);
});

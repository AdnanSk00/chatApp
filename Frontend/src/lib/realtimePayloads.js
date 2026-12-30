export function normalizeOnlineUserIds(userIds) {
  if (!Array.isArray(userIds) || userIds.some((id) => typeof id !== "string" || !/^[1-9]\d*$/.test(id))) {
    throw new TypeError("Presence payload must be an array of positive string IDs");
  }

  return [...new Set(userIds.map(Number))];
}

export function sortMessagesChronologically(messages) {
  return messages
    .map((message, index) => ({ message, index, timestamp: Date.parse(message.createdAt) }))
    .sort((left, right) => {
      const leftHasTimestamp = Number.isFinite(left.timestamp);
      const rightHasTimestamp = Number.isFinite(right.timestamp);

      if (leftHasTimestamp && rightHasTimestamp && left.timestamp !== right.timestamp) {
        return left.timestamp - right.timestamp;
      }
      if (leftHasTimestamp !== rightHasTimestamp) return leftHasTimestamp ? -1 : 1;
      return left.index - right.index;
    })
    .map(({ message }) => message);
}

export function mergeMessages(messages, additions) {
  const merged = [...messages];
  const ids = new Set(
    messages
      .filter((message) => message.id != null)
      .map((message) => String(message.id)),
  );

  for (const message of additions) {
    const id = message.id == null ? null : String(message.id);
    if (id !== null && ids.has(id)) continue;
    merged.push(message);
    if (id !== null) ids.add(id);
  }

  return sortMessagesChronologically(merged);
}

export function appendIncomingMessage(messages, message, selectedUserId) {
  if (selectedUserId == null || Number(message.senderId) !== Number(selectedUserId)) {
    return messages;
  }
  if (messages.some((existing) => String(existing.id) === String(message.id))) {
    return messages;
  }

  return mergeMessages(messages, [message]);
}

export function buildWebSocketUrl(apiBaseUrl, appOrigin) {
  const apiUrl = new URL(apiBaseUrl, appOrigin);
  if (apiUrl.protocol !== "http:" && apiUrl.protocol !== "https:") {
    throw new TypeError("API base URL must use HTTP or HTTPS");
  }

  const webSocketUrl = new URL("/ws", apiUrl);
  webSocketUrl.protocol = apiUrl.protocol === "https:" ? "wss:" : "ws:";
  return webSocketUrl.toString();
}

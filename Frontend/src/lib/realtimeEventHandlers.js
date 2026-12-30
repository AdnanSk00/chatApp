const handlers = new Map();

export function registerRealtimeHandler(eventName, handler) {
  handlers.set(eventName, handler);
}

export function dispatchRealtimeEvent(eventName, payload) {
  const handler = handlers.get(eventName);
  if (!handler) {
    console.error(`No realtime handler registered for ${eventName}`);
    return;
  }

  return handler(payload);
}

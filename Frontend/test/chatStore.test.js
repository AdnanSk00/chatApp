import assert from "node:assert/strict";
import test, { after } from "node:test";
import { axiosInstance } from "../src/lib/axios.js";
import { dispatchRealtimeEvent } from "../src/lib/realtimeEventHandlers.js";
import { useAuthStore } from "../src/store/useAuthStore.js";

const previousLocalStorage = globalThis.localStorage;
if (!globalThis.localStorage) {
  globalThis.localStorage = { getItem: () => null, setItem: () => {} };
}
const { useChatStore } = await import("../src/store/useChatStore.js");
after(() => {
  if (previousLocalStorage === undefined) delete globalThis.localStorage;
  else globalThis.localStorage = previousLocalStorage;
});

function deferred() {
  let resolve;
  let reject;
  const promise = new Promise((resolvePromise, rejectPromise) => {
    resolve = resolvePromise;
    reject = rejectPromise;
  });
  return { promise, resolve, reject };
}

function resetChatState() {
  useChatStore.setState({
    allContacts: [],
    chats: [],
    messages: [],
    messagesForUserId: null,
    selectedUser: null,
    isUsersLoading: false,
    isMessagesLoading: false,
  });
}

test("ignores delayed message loads after switching conversations", async () => {
  const originalGet = axiosInstance.get;
  const firstResponse = deferred();
  const secondResponse = deferred();
  axiosInstance.get = (url) => url === "/messages/1" ? firstResponse.promise : secondResponse.promise;
  resetChatState();
  useAuthStore.setState({ authUser: { id: 9 } });

  try {
    useChatStore.getState().setSelectedUser({ id: 1 });
    const firstLoad = useChatStore.getState().getMessagesByUserId(1);
    useChatStore.getState().setSelectedUser({ id: 2 });
    const secondLoad = useChatStore.getState().getMessagesByUserId(2);
    useChatStore.getState().handleIncomingMessage({
      id: 23,
      senderId: 2,
      receiverId: 9,
      createdAt: "2025-01-03T00:00:00Z",
    });

    secondResponse.resolve({ data: [{ id: 22, createdAt: "2025-01-02T00:00:00Z" }] });
    await secondLoad;
    firstResponse.resolve({ data: [{ id: 11, createdAt: "2025-01-01T00:00:00Z" }] });
    await firstLoad;

    assert.deepEqual(useChatStore.getState().messages.map((message) => message.id), [22, 23]);
    assert.equal(useChatStore.getState().messagesForUserId, 2);
    assert.equal(useChatStore.getState().isMessagesLoading, false);
  } finally {
    axiosInstance.get = originalGet;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("does not append a send response to a different selected conversation", async () => {
  const originalPost = axiosInstance.post;
  const response = deferred();
  axiosInstance.post = () => response.promise;
  resetChatState();
  useAuthStore.setState({ authUser: { id: 9 } });

  try {
    useChatStore.getState().setSelectedUser({ id: 1 });
    const send = useChatStore.getState().sendMessage({ text: "hello" });
    assert.equal(useChatStore.getState().messages.length, 1);
    assert.equal(useChatStore.getState().messages[0].receiverId, 1);

    useChatStore.getState().setSelectedUser({ id: 2 });
    response.resolve({ data: { id: 55, senderId: 9, receiverId: 1, text: "hello" } });
    await send;

    assert.deepEqual(useChatStore.getState().messages, []);
    assert.equal(useChatStore.getState().messagesForUserId, 2);
  } finally {
    axiosInstance.post = originalPost;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("deduplicates an incoming STOMP message against the active send REST response", async () => {
  const originalPost = axiosInstance.post;
  const response = deferred();
  axiosInstance.post = () => response.promise;
  resetChatState();
  useAuthStore.setState({ authUser: { id: 9 } });

  try {
    useChatStore.getState().setSelectedUser({ id: 9 });
    const send = useChatStore.getState().sendMessage({ text: "self-chat test" });
    useChatStore.getState().handleIncomingMessage({
      id: 77,
      senderId: 9,
      receiverId: 9,
      text: "self-chat test",
      createdAt: "2025-01-01T00:00:00Z",
    });
    assert.equal(useChatStore.getState().messages.length, 2);
    assert.ok(useChatStore.getState().messages.some((message) => message.id === 77));

    response.resolve({
      data: {
        id: 77,
        senderId: 9,
        receiverId: 9,
        text: "self-chat test",
        createdAt: "2025-01-01T00:00:00Z",
      },
    });
    await send;

    assert.deepEqual(useChatStore.getState().messages.map((message) => message.id), [77]);
  } finally {
    axiosInstance.post = originalPost;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("rejects incoming messages with missing or mismatched receiver IDs", () => {
  resetChatState();
  useAuthStore.setState({ authUser: { id: 9 } });
  useChatStore.setState({
    selectedUser: { id: 3 },
    messagesForUserId: 3,
  });

  try {
    useChatStore.getState().handleIncomingMessage({ id: 801, senderId: 3 });
    useChatStore.getState().handleIncomingMessage({ id: 802, senderId: 3, receiverId: 4 });
    useChatStore.getState().handleIncomingMessage({ id: 804, senderId: 3, receiverId: "9" });
    assert.deepEqual(useChatStore.getState().messages, []);

    useChatStore.getState().handleIncomingMessage({
      id: 803,
      senderId: 3,
      receiverId: 9,
      text: "valid",
      createdAt: "2025-01-01T00:00:00Z",
    });
    assert.deepEqual(useChatStore.getState().messages.map((message) => message.id), [803]);
  } finally {
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("refreshes chat partners for other conversations and deduplicates/sorts selected messages", async () => {
  const originalGet = axiosInstance.get;
  const partnerRefresh = deferred();
  let refreshCount = 0;
  axiosInstance.get = (url) => {
    if (url === "/messages/chats") {
      refreshCount += 1;
      return partnerRefresh.promise;
    }
    return Promise.resolve({ data: [] });
  };
  resetChatState();
  useAuthStore.setState({ authUser: { id: 9 } });

  try {
    useChatStore.setState({
      selectedUser: { id: 1 },
      messagesForUserId: 1,
      messages: [
        { id: 2, senderId: 9, receiverId: 1, createdAt: "2025-01-02T00:00:00Z" },
      ],
    });

    const offChatMessage = {
      id: 404,
      senderId: 3,
      receiverId: 9,
      createdAt: "2025-01-03T00:00:00Z",
    };
    useChatStore.getState().handleIncomingMessage(offChatMessage);
    useChatStore.getState().handleIncomingMessage(offChatMessage);
    assert.equal(refreshCount, 1);

    useChatStore.getState().handleIncomingMessage({
      id: 3, senderId: 1, receiverId: 9, createdAt: "2025-01-01T00:00:00Z",
    });
    useChatStore.getState().handleIncomingMessage({
      id: 3, senderId: 1, receiverId: 9, createdAt: "2025-01-01T00:00:00Z",
    });
    assert.deepEqual(useChatStore.getState().messages.map((message) => message.id), [3, 2]);

    partnerRefresh.resolve({ data: [] });
    await new Promise((resolve) => setTimeout(resolve, 0));
  } finally {
    axiosInstance.get = originalGet;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("coalesces concurrent identical archive updates and retries failed refreshes", async () => {
  const originalGet = axiosInstance.get;
  const contactsResponse = deferred();
  const chatsResponse = deferred();
  let contactsCalls = 0;
  let chatsCalls = 0;
  axiosInstance.get = (url) => {
    if (url === "/messages/contacts") {
      contactsCalls += 1;
      if (contactsCalls === 1) return contactsResponse.promise;
      return Promise.reject(new Error("Contacts unavailable"));
    }
    if (url === "/messages/chats") {
      chatsCalls += 1;
      if (chatsCalls === 1) return chatsResponse.promise;
      return Promise.resolve({ data: [] });
    }
    throw new Error(`Unexpected request: ${url}`);
  };
  resetChatState();
  useAuthStore.setState({ authUser: { id: 9 } });

  try {
    const update = { archivedChats: [901, 902] };
    const first = dispatchRealtimeEvent("archivedUpdated", update);
    const duplicate = dispatchRealtimeEvent("archivedUpdated", { archivedChats: [902, 901, 901] });
    assert.equal(first, duplicate);
    await Promise.resolve();
    assert.equal(contactsCalls, 1);
    assert.equal(chatsCalls, 0);

    contactsResponse.resolve({ data: [] });
    await new Promise((resolve) => setTimeout(resolve, 0));
    chatsResponse.resolve({ data: [] });
    await Promise.all([first, duplicate]);
    assert.equal(contactsCalls, 1);
    assert.equal(chatsCalls, 1);

    const failedRefresh = await dispatchRealtimeEvent("archivedUpdated", update);
    assert.equal(failedRefresh, false);
    assert.equal(contactsCalls, 2);
    assert.equal(chatsCalls, 2);

    const retry = await dispatchRealtimeEvent("archivedUpdated", update);
    assert.equal(retry, false);
    assert.equal(contactsCalls, 3);
    assert.equal(chatsCalls, 3);
  } finally {
    axiosInstance.get = originalGet;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("refreshes for archive, unarchive, and a repeated archive snapshot", async () => {
  const originalGet = axiosInstance.get;
  let contactsCalls = 0;
  let chatsCalls = 0;
  axiosInstance.get = (url) => {
    if (url === "/messages/contacts") {
      contactsCalls += 1;
      return Promise.resolve({ data: [] });
    }
    if (url === "/messages/chats") {
      chatsCalls += 1;
      return Promise.resolve({ data: [] });
    }
    throw new Error(`Unexpected request: ${url}`);
  };
  resetChatState();
  useAuthStore.setState({ authUser: { id: 9 } });

  try {
    await dispatchRealtimeEvent("archivedUpdated", { archivedChats: [712] });
    await dispatchRealtimeEvent("archivedUpdated", { archivedChats: [] });
    await dispatchRealtimeEvent("archivedUpdated", { archivedChats: [712] });

    assert.equal(contactsCalls, 3);
    assert.equal(chatsCalls, 3);
  } finally {
    axiosInstance.get = originalGet;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("archive refresh handles failures without an HTTP response", async () => {
  const originalGet = axiosInstance.get;
  axiosInstance.get = async () => {
    throw new Error("Network unavailable");
  };
  resetChatState();
  useAuthStore.setState({ authUser: { id: 9 } });

  try {
    await assert.doesNotReject(useChatStore.getState().refreshAfterArchiveUpdate());
  } finally {
    axiosInstance.get = originalGet;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("overlapping archive, unarchive, and archive events trigger a fresh final refresh", async () => {
  const originalGet = axiosInstance.get;
  const contacts1 = deferred();
  const contacts2 = deferred();
  const contacts3 = deferred();
  let contactsCalls = 0;
  let chatsCalls = 0;
  axiosInstance.get = (url) => {
    if (url === "/messages/contacts") {
      contactsCalls += 1;
      if (contactsCalls === 1) return contacts1.promise;
      if (contactsCalls === 2) return contacts2.promise;
      return contacts3.promise;
    }
    if (url === "/messages/chats") {
      chatsCalls += 1;
      if (chatsCalls === 1) return Promise.resolve({ data: [{ id: 712, isArchived: true }] });
      if (chatsCalls === 2) return Promise.resolve({ data: [{ id: 712, isArchived: false }] });
      return Promise.resolve({ data: [{ id: 712, isArchived: true }] });
    }
    throw new Error(`Unexpected request: ${url}`);
  };
  resetChatState();
  useAuthStore.setState({ authUser: { id: 9 } });

  try {
    const first = dispatchRealtimeEvent("archivedUpdated", { archivedChats: [712] });
    const second = dispatchRealtimeEvent("archivedUpdated", { archivedChats: [] });
    const third = dispatchRealtimeEvent("archivedUpdated", { archivedChats: [712] });

    assert.notEqual(first, third);
    await Promise.resolve();
    assert.equal(contactsCalls, 3);

    contacts1.resolve({ data: [{ id: 712, isArchived: true }] });
    contacts2.resolve({ data: [{ id: 712, isArchived: false }] });
    contacts3.resolve({ data: [{ id: 712, isArchived: true }] });
    await Promise.all([first, second, third]);

    assert.deepEqual(useChatStore.getState().allContacts, [{ id: 712, isArchived: true }]);
    assert.deepEqual(useChatStore.getState().chats, [{ id: 712, isArchived: true }]);
  } finally {
    axiosInstance.get = originalGet;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("resets chat state and invalidates in-flight requests on logout and account switch without resetting on profile update", async () => {
  const originalGet = axiosInstance.get;
  const originalPost = axiosInstance.post;
  const delayedMessages = deferred();
  const delayedSend = deferred();
  axiosInstance.get = (url) => {
    if (url === "/messages/2") return delayedMessages.promise;
    return Promise.resolve({ data: [] });
  };
  axiosInstance.post = () => delayedSend.promise;
  resetChatState();
  useAuthStore.setState({ authUser: { id: 1, profilePic: "old.png" } });

  try {
    useChatStore.setState({
      allContacts: [{ id: 2 }],
      chats: [{ id: 2 }],
      activeTab: "contacts",
      isSoundEnabled: true,
    });
    useChatStore.getState().setSelectedUser({ id: 2 });
    const loadPromise = useChatStore.getState().getMessagesByUserId(2);
    const sendPromise = useChatStore.getState().sendMessage({ text: "secret from user 1" });

    // Profile update for the same user must NOT reset chat state
    useAuthStore.setState({ authUser: { id: 1, profilePic: "new.png" } });
    assert.equal(useChatStore.getState().selectedUser?.id, 2);
    assert.equal(useChatStore.getState().messages.length, 1);
    assert.equal(useChatStore.getState().activeTab, "contacts");

    // Logout clears chat state but preserves isSoundEnabled
    useAuthStore.setState({ authUser: null });
    assert.deepEqual(useChatStore.getState().allContacts, []);
    assert.deepEqual(useChatStore.getState().chats, []);
    assert.deepEqual(useChatStore.getState().messages, []);
    assert.equal(useChatStore.getState().messagesForUserId, null);
    assert.equal(useChatStore.getState().selectedUser, null);
    assert.equal(useChatStore.getState().activeTab, "chats");
    assert.equal(useChatStore.getState().isUsersLoading, false);
    assert.equal(useChatStore.getState().isMessagesLoading, false);
    assert.equal(useChatStore.getState().isSoundEnabled, true);

    // User 2 logs in and opens chat with user 2; late responses from user 1 must be ignored
    useAuthStore.setState({ authUser: { id: 3 } });
    useChatStore.getState().setSelectedUser({ id: 2 });
    delayedMessages.resolve({ data: [{ id: 901, senderId: 1, receiverId: 2, text: "user 1 history" }] });
    delayedSend.resolve({ data: { id: 902, senderId: 1, receiverId: 2, text: "secret from user 1" } });
    await Promise.all([loadPromise, sendPromise]);

    assert.deepEqual(useChatStore.getState().messages, []);
  } finally {
    axiosInstance.get = originalGet;
    axiosInstance.post = originalPost;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("archive and unarchive failure logging omits raw Axios errors and sensitive config", async () => {
  const originalPost = axiosInstance.post;
  const originalConsoleError = console.error;
  const loggedCalls = [];
  console.error = (...args) => loggedCalls.push(args);
  resetChatState();
  useAuthStore.setState({ authUser: { id: 1 } });

  try {
    const httpError = {
      message: "Request failed",
      config: { headers: { Cookie: "jwt=secret-token" } },
      response: { status: 500, data: { message: "Server error" } },
    };
    axiosInstance.post = () => Promise.reject(httpError);
    await useChatStore.getState().archiveUser(2);

    const networkError = {
      message: "Network Error",
      config: { headers: { Authorization: "Bearer secret" } },
    };
    axiosInstance.post = () => Promise.reject(networkError);
    await useChatStore.getState().unarchiveUser(2);

    assert.deepEqual(loggedCalls, [
      ["Archive failed", 500],
      ["Unarchive failed"],
    ]);
  } finally {
    axiosInstance.post = originalPost;
    console.error = originalConsoleError;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("stale archive REST response does not overwrite newer overlapping unarchive REST response", async () => {
  const originalPost = axiosInstance.post;
  const originalGet = axiosInstance.get;
  const slowArchive = deferred();
  const fastUnarchive = deferred();
  let refreshCount = 0;

  axiosInstance.post = (url) => {
    if (url === "/users/5/archive") return slowArchive.promise;
    if (url === "/users/5/unarchive") return fastUnarchive.promise;
    throw new Error(`Unexpected POST: ${url}`);
  };
  axiosInstance.get = (url) => {
    if (url === "/messages/contacts") {
      refreshCount += 1;
      return Promise.resolve({ data: [{ id: 5, isArchived: false }] });
    }
    if (url === "/messages/chats") {
      return Promise.resolve({ data: [{ id: 5, isArchived: false }] });
    }
    throw new Error(`Unexpected GET: ${url}`);
  };
  resetChatState();
  useAuthStore.setState({ authUser: { id: 9 } });
  useChatStore.setState({
    chats: [{ id: 5, isArchived: false }],
    allContacts: [{ id: 5, isArchived: false }],
  });

  try {
    const archiveReq = useChatStore.getState().archiveUser(5);
    const unarchiveReq = useChatStore.getState().unarchiveUser(5);

    fastUnarchive.resolve({ data: { archivedChats: [] } });
    await unarchiveReq;
    assert.equal(useChatStore.getState().chats[0].isArchived, false);

    // Late archive REST response must NOT overwrite with isArchived: true; it reconciles via refresh
    slowArchive.resolve({ data: { archivedChats: [5] } });
    await archiveReq;
    await new Promise((resolve) => setTimeout(resolve, 0));

    assert.equal(refreshCount >= 1, true);
    assert.equal(useChatStore.getState().chats[0].isArchived, false);
    assert.equal(useChatStore.getState().allContacts[0].isArchived, false);
  } finally {
    axiosInstance.post = originalPost;
    axiosInstance.get = originalGet;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});

test("archive refresh does not start or continue after logout", async () => {
  const originalGet = axiosInstance.get;
  const contactsDeferred = deferred();
  let contactsCalls = 0;
  let chatsCalls = 0;
  axiosInstance.get = (url) => {
    if (url === "/messages/contacts") {
      contactsCalls += 1;
      return contactsDeferred.promise;
    }
    if (url === "/messages/chats") {
      chatsCalls += 1;
      return Promise.resolve({ data: [] });
    }
    throw new Error(`Unexpected GET: ${url}`);
  };
  resetChatState();

  try {
    // When logged out, archive refresh does not start at all
    useAuthStore.setState({ authUser: null });
    const skipped = await dispatchRealtimeEvent("archivedUpdated", { archivedChats: [5] });
    assert.equal(skipped, false);
    assert.equal(contactsCalls, 0);
    assert.equal(chatsCalls, 0);

    // If logout occurs mid-refresh (during contacts fetch), chats fetch must not start
    useAuthStore.setState({ authUser: { id: 9 } });
    const inFlight = useChatStore.getState().refreshAfterArchiveUpdate();
    assert.equal(contactsCalls, 1);
    useAuthStore.setState({ authUser: null });
    contactsDeferred.resolve({ data: [{ id: 5 }] });
    const midLogoutResult = await inFlight;
    assert.equal(midLogoutResult, false);
    assert.equal(chatsCalls, 0);
  } finally {
    axiosInstance.get = originalGet;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
});
async function withArchiveScenario(run) {
  const originalPost = axiosInstance.post;
  const originalGet = axiosInstance.get;
  const posts = [];
  const scenario = {
    serverArchived: false,
    contactsCalls: 0,
    chatsCalls: 0,
    posts,
    getHandler: null,
  };
  scenario.list = (archived = scenario.serverArchived) => [{ id: 5, isArchived: archived }];
  scenario.assertState = (archived) => {
    assert.deepEqual(useChatStore.getState().chats, scenario.list(archived));
    assert.deepEqual(useChatStore.getState().allContacts, scenario.list(archived));
  };
  scenario.flush = () => new Promise((resolve) => setTimeout(resolve, 0));

  axiosInstance.post = (url) => {
    if (url !== "/users/5/archive" && url !== "/users/5/unarchive") {
      throw new Error(`Unexpected POST: ${url}`);
    }
    scenario.serverArchived = url === "/users/5/archive";
    const request = { ...deferred(), url, archived: scenario.serverArchived };
    posts.push(request);
    return request.promise;
  };
  axiosInstance.get = (url) => {
    if (url !== "/messages/contacts" && url !== "/messages/chats") {
      throw new Error(`Unexpected GET: ${url}`);
    }
    if (url === "/messages/contacts") scenario.contactsCalls += 1;
    else scenario.chatsCalls += 1;
    const snapshot = { data: scenario.list() };
    const custom = scenario.getHandler?.(url, snapshot);
    return custom ?? Promise.resolve(snapshot);
  };

  useAuthStore.setState({ authUser: null });
  useAuthStore.setState({ authUser: { id: 9 } });
  resetChatState();
  useChatStore.setState({ chats: scenario.list(), allContacts: scenario.list() });

  try {
    await run(scenario);
  } finally {
    axiosInstance.post = originalPost;
    axiosInstance.get = originalGet;
    useAuthStore.setState({ authUser: null });
    resetChatState();
  }
}

function resolveArchiveRequest(request) {
  request.resolve({ data: { archivedChats: request.archived ? [5] : [] } });
}

test("late archive REST response does not overwrite newer archive state from another tab via STOMP", { timeout: 5000 }, async () => {
  await withArchiveScenario(async (s) => {
    const request = useChatStore.getState().archiveUser(5);
    assert.equal(s.serverArchived, true);

    // Another tab unarchives the chat before this tab receives its REST response.
    s.serverArchived = false;
    await dispatchRealtimeEvent("archivedUpdated", { archivedChats: [] });
    s.assertState(false);

    // Hold the reconciliation refresh to verify the late REST payload is not applied.
    const held = deferred();
    s.getHandler = async (url, snapshot) => {
      if (url === "/messages/contacts") await held.promise;
      return snapshot;
    };
    try {
      resolveArchiveRequest(s.posts[0]);
      await request;
      assert.equal(s.contactsCalls, 2);
      s.assertState(false);
    } finally {
      held.resolve();
    }
    await s.flush();
    s.assertState(false);
  });
});

test("archive ends correctly when its own STOMP event arrives before the REST response", { timeout: 5000 }, async () => {
  await withArchiveScenario(async (s) => {
    const first = useChatStore.getState().archiveUser(5);
    await dispatchRealtimeEvent("archivedUpdated", { archivedChats: [5] });
    s.assertState(true);
    resolveArchiveRequest(s.posts[0]);
    await first;
    await s.flush();
    s.assertState(true);

    // The same operation also ends correctly when the REST response arrives before its refresh.
    const second = useChatStore.getState().unarchiveUser(5);
    const eventRefresh = dispatchRealtimeEvent("archivedUpdated", { archivedChats: [] });
    resolveArchiveRequest(s.posts[1]);
    await second;
    await eventRefresh;
    await s.flush();
    s.assertState(false);

    // With STOMP disconnected, a single REST operation still applies its response directly.
    const contactsBefore = s.contactsCalls;
    const third = useChatStore.getState().archiveUser(5);
    resolveArchiveRequest(s.posts[2]);
    await third;
    await s.flush();
    s.assertState(true);
    assert.equal(s.contactsCalls, contactsBefore);
  });
});

test("rapid REST archive, unarchive, and archive with out-of-order responses ends on the final server state", { timeout: 5000 }, async () => {
  await withArchiveScenario(async (s) => {
    const first = useChatStore.getState().archiveUser(5);
    const second = useChatStore.getState().unarchiveUser(5);
    const third = useChatStore.getState().archiveUser(5);
    assert.deepEqual(s.posts.map((p) => p.url), [
      "/users/5/archive",
      "/users/5/unarchive",
      "/users/5/archive",
    ]);

    resolveArchiveRequest(s.posts[2]);
    await third;
    s.assertState(true);
    await dispatchRealtimeEvent("archivedUpdated", { archivedChats: [5] });
    s.assertState(true);

    const held = deferred();
    s.getHandler = async (url, snapshot) => {
      if (url === "/messages/contacts") await held.promise;
      return snapshot;
    };
    try {
      resolveArchiveRequest(s.posts[1]);
      await second;
      s.assertState(true);

      resolveArchiveRequest(s.posts[0]);
      await first;
      s.assertState(true);
    } finally {
      held.resolve();
    }
    await s.flush();
    s.assertState(true);
    assert.equal(useChatStore.getState().isUsersLoading, false);
  });
});

test("archive reconciles with a list load already in flight when STOMP is disconnected", { timeout: 5000 }, async (t) => {
  const originalStompClient = useAuthStore.getState().stompClient;
  useAuthStore.setState({ stompClient: null });
  try {
    for (const kind of ["archive refresh", "chat partners load"]) {
      await t.test(kind, async () => {
        await withArchiveScenario(async (s) => {
          const oldResponse = deferred();
          const delayedUrl = kind === "archive refresh" ? "/messages/contacts" : "/messages/chats";
          s.getHandler = (url, snapshot) => {
            if (url === delayedUrl) {
              s.getHandler = null;
              return oldResponse.promise.then(() => snapshot);
            }
            return null;
          };

          // Capture the server snapshot now, before the archive operation.
          const oldLoad = kind === "archive refresh"
            ? useChatStore.getState().refreshAfterArchiveUpdate()
            : useChatStore.getState().getMyChatPartners();

          try {
            const request = useChatStore.getState().archiveUser(5);
            resolveArchiveRequest(s.posts[0]);
            await request;
            await s.flush();
            s.assertState(true);
          } finally {
            oldResponse.resolve();
            await oldLoad;
          }
          await s.flush();
          s.assertState(true);
          assert.equal(useChatStore.getState().isUsersLoading, false);
        });
      });
    }
  } finally {
    useAuthStore.setState({ stompClient: originalStompClient });
  }
});

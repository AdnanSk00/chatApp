import assert from "node:assert/strict";
import test from "node:test";
import { axiosInstance } from "../src/lib/axios.js";
import toast from "react-hot-toast";
import { registerRealtimeHandler } from "../src/lib/realtimeEventHandlers.js";
import { useAuthStore } from "../src/store/useAuthStore.js";

class FakeStompClient {
  constructor(options) {
    this.options = options;
    this.active = false;
    this.subscriptions = [];
    this.deactivated = false;
    this.deactivationCalls = [];
    this.failGracefulDeactivation = false;
    this.neverSettleGracefulDeactivation = false;
  }

  activate() {
    this.active = true;
  }

  deactivate(options) {
    this.deactivationCalls.push(options);
    if (this.failGracefulDeactivation && !options?.force) {
      return Promise.reject(new Error("Socket already closed"));
    }
    if (this.neverSettleGracefulDeactivation && !options?.force) {
      return new Promise(() => {});
    }
    this.active = false;
    this.deactivated = true;
    return Promise.resolve();
  }

  subscribe(destination, callback) {
    const subscription = {
      destination,
      callback,
      unsubscribed: false,
      unsubscribe() {
        this.unsubscribed = true;
      },
    };
    this.subscriptions.push(subscription);
    return subscription;
  }
}

test("connects once after authentication, restores subscriptions on reconnect, and cleans up", async () => {
  const previousWindow = globalThis.window;
  globalThis.window = { location: { origin: "http://localhost:5173" } };
  const received = [];
  registerRealtimeHandler("newMessage", (payload) => received.push(["newMessage", payload]));
  registerRealtimeHandler("archivedUpdated", (payload) => received.push(["archivedUpdated", payload]));

  let client;
  const createClient = (options) => {
    client = new FakeStompClient(options);
    return client;
  };
  useAuthStore.setState({ authUser: null, stompClient: null, onlineUsers: [] });
  useAuthStore.getState().connectSocket(createClient);
  assert.equal(client, undefined);

  useAuthStore.setState({ authUser: { id: 17 } });
  await useAuthStore.getState().connectSocket(createClient);
  useAuthStore.getState().connectSocket(createClient);

  assert.equal(client.options.brokerURL, "ws://localhost:5173/ws");
  assert.equal(client.options.reconnectDelay, 5000);
  assert.equal(client.options.connectHeaders, undefined);
  assert.equal(client.active, true);

  client.options.onConnect();
  assert.deepEqual(
    client.subscriptions.map((subscription) => subscription.destination),
    [
      "/app/presence",
      "/topic/presence",
      "/user/queue/newMessage",
      "/user/queue/archivedUpdated",
    ],
  );
  client.subscriptions[0].callback({ body: '["3","17"]' });
  assert.deepEqual(useAuthStore.getState().onlineUsers, [3, 17]);
  client.subscriptions[2].callback({
    body: JSON.stringify({ id: 5, senderId: 3, receiverId: 17, text: "hello" }),
  });
  const archiveUpdate = { archivedChats: [3] };
  client.subscriptions[3].callback({ body: JSON.stringify(archiveUpdate) });
  assert.deepEqual(received, [
    ["newMessage", { id: 5, senderId: 3, receiverId: 17, text: "hello" }],
    ["archivedUpdated", archiveUpdate],
  ]);

  client.options.onWebSocketClose();
  assert.deepEqual(useAuthStore.getState().onlineUsers, []);
  client.options.onConnect();
  assert.equal(client.subscriptions.length, 8);

  const latestSubscriptions = client.subscriptions.slice(4);
  await useAuthStore.getState().disconnectSocket();
  assert.equal(client.deactivated, true);
  assert.ok(latestSubscriptions.every((subscription) => subscription.unsubscribed));
  assert.equal(useAuthStore.getState().stompClient, null);
  assert.deepEqual(useAuthStore.getState().onlineUsers, []);
  globalThis.window = previousWindow;
});

test("serializes Strict Mode setup and cleanup without leaving duplicate STOMP clients", async () => {
  const previousWindow = globalThis.window;
  globalThis.window = { location: { origin: "http://localhost:5173" } };
  const clients = [];
  const createClient = (options) => {
    const client = new FakeStompClient(options);
    clients.push(client);
    return client;
  };
  useAuthStore.setState({ authUser: { id: 21 }, stompClient: null, stompUserId: null, onlineUsers: [] });

  try {
    const firstSetup = useAuthStore.getState().connectSocket(createClient);
    const strictModeCleanup = useAuthStore.getState().disconnectSocket();
    const secondSetup = useAuthStore.getState().connectSocket(createClient);
    await Promise.all([firstSetup, strictModeCleanup, secondSetup]);

    assert.equal(clients.length, 1);
    assert.equal(useAuthStore.getState().stompClient, clients[0]);
    assert.equal(clients[0].active, true);

    await useAuthStore.getState().disconnectSocket();
    useAuthStore.setState({ authUser: null });
  } finally {
    globalThis.window = previousWindow;
  }
});

test("completes logout and force-deactivates when graceful STOMP cleanup fails", async () => {
  const originalPost = axiosInstance.post;
  const client = new FakeStompClient({});
  client.active = true;
  client.failGracefulDeactivation = true;
  axiosInstance.post = async () => ({ data: {} });
  useAuthStore.setState({
    authUser: { id: 22 },
    stompClient: client,
    stompUserId: 22,
    onlineUsers: [22],
  });

  try {
    await useAuthStore.getState().logout();
    assert.equal(useAuthStore.getState().authUser, null);
    assert.equal(useAuthStore.getState().stompClient, null);
    assert.equal(client.deactivated, true);
    assert.equal(client.deactivationCalls.length, 2);
    assert.equal(client.deactivationCalls[1].force, true);
  } finally {
    axiosInstance.post = originalPost;
    useAuthStore.setState({ authUser: null, stompClient: null, stompUserId: null, onlineUsers: [] });
  }
});

test("validates the STOMP message receiver against the authenticated account", async () => {
  const previousWindow = globalThis.window;
  globalThis.window = { location: { origin: "http://localhost:5173" } };
  const received = [];
  registerRealtimeHandler("newMessage", (payload) => received.push(payload));
  const clientFactory = (options) => new FakeStompClient(options);
  useAuthStore.setState({
    authUser: { id: 17 },
    stompClient: null,
    stompUserId: null,
    onlineUsers: [],
  });

  try {
    await useAuthStore.getState().connectSocket(clientFactory);
    const client = useAuthStore.getState().stompClient;
    client.options.onConnect();
    const messageSubscription = client.subscriptions.find(
      (subscription) => subscription.destination === "/user/queue/newMessage",
    );
    messageSubscription.callback({ body: JSON.stringify({ id: 1, senderId: 3 }) });
    messageSubscription.callback({
      body: JSON.stringify({ id: 2, senderId: 3, receiverId: 18 }),
    });
    messageSubscription.callback({
      body: JSON.stringify({ id: 3, senderId: 3, receiverId: 17 }),
    });

    assert.deepEqual(received, [{ id: 3, senderId: 3, receiverId: 17 }]);
    await useAuthStore.getState().disconnectSocket();
  } finally {
    useAuthStore.setState({ authUser: null });
    globalThis.window = previousWindow;
  }
});

test("forces cleanup after a graceful deactivation never settles", async () => {
  const previousWindow = globalThis.window;
  globalThis.window = { location: { origin: "http://localhost:5173" } };
  const oldClient = new FakeStompClient({});
  oldClient.active = true;
  oldClient.neverSettleGracefulDeactivation = true;
  const newClients = [];
  useAuthStore.setState({
    authUser: { id: 32 },
    stompClient: oldClient,
    stompUserId: 31,
    onlineUsers: [],
  });

  try {
    await useAuthStore.getState().connectSocket((options) => {
      const client = new FakeStompClient(options);
      newClients.push(client);
      return client;
    });

    assert.deepEqual(oldClient.deactivationCalls, [undefined, { force: true }]);
    assert.equal(oldClient.active, false);
    assert.equal(newClients.length, 1);
    assert.equal(useAuthStore.getState().stompClient, newClients[0]);
    assert.equal(newClients[0].active, true);
    await useAuthStore.getState().disconnectSocket();
  } finally {
    useAuthStore.setState({ authUser: null });
    globalThis.window = previousWindow;
  }
});

test("recovers after a synchronous connection setup failure", async () => {
  const previousWindow = globalThis.window;
  globalThis.window = { location: { origin: "http://localhost:5173" } };
  useAuthStore.setState({
    authUser: { id: 41 },
    stompClient: null,
    stompUserId: null,
    onlineUsers: [],
  });

  try {
    await assert.rejects(
      useAuthStore.getState().connectSocket(() => {
        throw new Error("Client creation failed");
      }),
      /Client creation failed/,
    );
    assert.equal(useAuthStore.getState().stompClient, null);

    await useAuthStore.getState().connectSocket((options) => new FakeStompClient(options));
    assert.equal(useAuthStore.getState().stompClient.active, true);
    await useAuthStore.getState().disconnectSocket();
  } finally {
    useAuthStore.setState({ authUser: null });
    globalThis.window = previousWindow;
  }
});

test("handles login network and HTTP errors without throwing from the catch handler", async () => {
  const originalPost = axiosInstance.post;
  const originalToastError = toast.error;
  const shownErrors = [];
  toast.error = (message) => shownErrors.push(message);

  try {
    axiosInstance.post = async () => {
      throw new Error("Network Error");
    };
    await assert.doesNotReject(useAuthStore.getState().login({}));
    assert.equal(shownErrors.at(-1), "Network Error");

    axiosInstance.post = async () => {
      const error = new Error("Request failed");
      error.response = { data: { message: "Invalid credentials" } };
      throw error;
    };
    await assert.doesNotReject(useAuthStore.getState().login({}));
    assert.equal(shownErrors.at(-1), "Invalid credentials");
  } finally {
    axiosInstance.post = originalPost;
    toast.error = originalToastError;
  }
});

test("profile update diagnostics never log Axios request data or image payloads", async () => {
  const originalPut = axiosInstance.put;
  const originalToastError = toast.error;
  const originalConsoleError = console.error;
  const originalConsoleLog = console.log;
  const originalConsoleWarn = console.warn;
  const sensitiveImage = "data:image/png;base64,sensitive-image-content";
  const sensitiveToken = "Bearer sensitive-token";
  const requestConfig = {
    data: JSON.stringify({ profilePic: sensitiveImage }),
    headers: { Authorization: sensitiveToken },
  };
  const requestError = new Error("Request failed");
  requestError.config = requestConfig;
  requestError.request = { body: sensitiveImage };
  requestError.response = {
    status: 502,
    data: { message: "Image upload failed" },
    config: requestConfig,
  };
  const loggedErrors = [];
  const loggedMessages = [];
  const loggedWarnings = [];
  const shownErrors = [];
  console.error = (...args) => loggedErrors.push(args);
  console.log = (...args) => loggedMessages.push(args);
  console.warn = (...args) => loggedWarnings.push(args);
  toast.error = (message) => shownErrors.push(message);
  axiosInstance.put = async () => {
    throw requestError;
  };

  try {
    const result = await useAuthStore.getState().updateProfile({ profilePic: sensitiveImage });

    assert.equal(result, null);
    assert.deepEqual(shownErrors, ["Image upload failed"]);
    assert.deepEqual(loggedErrors, [["Profile update failed", 502]]);
    assert.deepEqual(loggedMessages, []);
    assert.deepEqual(loggedWarnings, []);
    assert.equal(
      JSON.stringify([...loggedErrors, ...loggedMessages, ...loggedWarnings]).includes(sensitiveImage),
      false,
    );
    assert.equal(
      JSON.stringify([...loggedErrors, ...loggedMessages, ...loggedWarnings]).includes(sensitiveToken),
      false,
    );
  } finally {
    axiosInstance.put = originalPut;
    toast.error = originalToastError;
    console.error = originalConsoleError;
    console.log = originalConsoleLog;
    console.warn = originalConsoleWarn;
  }
});

test("updateProfile updates current user and ignores stale responses after logout, re-login, or account switch", async () => {
  const originalPut = axiosInstance.put;
  const originalPost = axiosInstance.post;
  const originalToastSuccess = toast.success;
  const originalToastError = toast.error;
  const successToasts = [];
  const errorToasts = [];
  toast.success = (msg) => successToasts.push(msg);
  toast.error = (msg) => errorToasts.push(msg);

  const deferred = () => {
    let resolve;
    let reject;
    const promise = new Promise((res, rej) => {
      resolve = res;
      reject = rej;
    });
    return { promise, resolve, reject };
  };

  try {
    // 1. Normal successful profile update for active session
    useAuthStore.setState({ authUser: { id: 1, fullName: "User A", profilePic: "old.png" } });
    axiosInstance.put = async () => ({
      data: { id: 1, fullName: "User A", profilePic: "new.png" },
    });
    const okResult = await useAuthStore.getState().updateProfile({ profilePic: "data:image/png;base64,ok" });
    assert.equal(okResult?.profilePic, "new.png");
    assert.equal(useAuthStore.getState().authUser?.profilePic, "new.png");
    assert.equal(successToasts.length, 1);

    // 2. Logout during upload: late response must not restore User A or show toasts
    const duringLogout = deferred();
    axiosInstance.put = () => duringLogout.promise;
    axiosInstance.post = async () => ({ data: { message: "Logged out successfully" } });
    const pendingLogoutUpdate = useAuthStore.getState().updateProfile({ profilePic: "data:image/png;base64,stale1" });
    await useAuthStore.getState().logout();
    duringLogout.resolve({ data: { id: 1, fullName: "User A", profilePic: "stale1.png" } });
    const staleLogoutResult = await pendingLogoutUpdate;
    assert.equal(staleLogoutResult, null);
    assert.equal(useAuthStore.getState().authUser, null);

    // 3. Account switch during upload (User A -> User B): late response and late error ignored
    useAuthStore.setState({ authUser: { id: 1, fullName: "User A", profilePic: "a.png" } });
    const duringSwitch = deferred();
    axiosInstance.put = () => duringSwitch.promise;
    const pendingSwitchUpdate = useAuthStore.getState().updateProfile({ profilePic: "data:image/png;base64,stale2" });
    useAuthStore.setState({ authUser: { id: 2, fullName: "User B", profilePic: "b.png" } });
    duringSwitch.resolve({ data: { id: 1, fullName: "User A", profilePic: "stale2.png" } });
    assert.equal(await pendingSwitchUpdate, null);
    assert.equal(useAuthStore.getState().authUser?.id, 2);
    assert.equal(useAuthStore.getState().authUser?.profilePic, "b.png");

    // 4. Same user logs out and logs back in (A -> logout -> A): earlier session's late error/response ignored
    useAuthStore.setState({ authUser: { id: 1, fullName: "User A", profilePic: "a1.png" } });
    const duringRelogin = deferred();
    axiosInstance.put = () => duringRelogin.promise;
    const pendingReloginUpdate = useAuthStore.getState().updateProfile({ profilePic: "data:image/png;base64,stale3" });
    await useAuthStore.getState().logout();
    axiosInstance.post = async () => ({ data: { id: 1, fullName: "User A", profilePic: "a2.png" } });
    await useAuthStore.getState().login({ email: "a@example.test", password: "secret" });
    const errorCountBefore = errorToasts.length;
    duringRelogin.reject(new Error("Stale failure"));
    assert.equal(await pendingReloginUpdate, null);
    assert.equal(useAuthStore.getState().authUser?.profilePic, "a2.png");
    assert.equal(errorToasts.length, errorCountBefore);
  } finally {
    axiosInstance.put = originalPut;
    axiosInstance.post = originalPost;
    toast.success = originalToastSuccess;
    toast.error = originalToastError;
    useAuthStore.setState({ authUser: null });
  }
});

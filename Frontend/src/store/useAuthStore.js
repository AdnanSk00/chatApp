import { create } from 'zustand'
import { axiosInstance, getWebSocketUrl } from "../lib/axios.js"
import toast from "react-hot-toast"
import { Client } from "@stomp/stompjs";
import { normalizeOnlineUserIds } from "../lib/realtimePayloads.js";
import { dispatchRealtimeEvent } from "../lib/realtimeEventHandlers.js";

const PRESENCE_SNAPSHOT_DESTINATION = "/app/presence";
const PRESENCE_TOPIC_DESTINATION = "/topic/presence";
const NEW_MESSAGE_DESTINATION = "/user/queue/newMessage";
const ARCHIVED_UPDATED_DESTINATION = "/user/queue/archivedUpdated";
const RECONNECT_DELAY_MS = 5000;
const DEACTIVATION_TIMEOUT_MS = 1000;

let activeSubscriptions = [];
let socketLifecycle = Promise.resolve();
let socketGeneration = 0;
let authSessionVersion = 0;

function isSameId(left, right) {
    return left != null && right != null && String(left) === String(right);
}

function logSafeFailure(label, error) {
    const status = error?.response?.status;
    if (Number.isInteger(status) && status >= 100 && status <= 599) {
        console.error(label, status);
        return;
    }
    console.error(label);
}

function unsubscribeActiveSubscriptions() {
    for (const subscription of activeSubscriptions) {
        try {
            subscription.unsubscribe();
        } catch {
            console.error("Failed to unsubscribe from Spring STOMP destination");
        }
    }
    activeSubscriptions = [];
}

function withTimeout(promise, message) {
    let timeoutId;
    const timeout = new Promise((_, reject) => {
        timeoutId = setTimeout(() => reject(new Error(message)), DEACTIVATION_TIMEOUT_MS);
    });

    return Promise.race([promise, timeout]).finally(() => clearTimeout(timeoutId));
}

async function deactivateClient(client) {
    if (!client) return;
    try {
        await withTimeout(
            Promise.resolve().then(() => client.deactivate()),
            "Graceful STOMP deactivation timed out",
        );
    } catch {
        console.error("Failed to gracefully deactivate STOMP client");
        try {
            await withTimeout(
                Promise.resolve().then(() => client.deactivate({ force: true })),
                "Forced STOMP deactivation timed out",
            );
        } catch {
            console.error("Failed to force-deactivate STOMP client");
            try {
                client.forceDisconnect?.();
            } catch {
                console.error("Failed to close stale STOMP transport");
            }
        }
    }
}

function parseStompPayload(frame, eventName) {
    try {
        return JSON.parse(frame.body);
    } catch {
        console.error(`Invalid ${eventName} STOMP payload`);
        return null;
    }
}

export const useAuthStore = create((set, get) => ({
    authUser: null,
    isCheckingAuth: true,
    isSigningUp: false,
    isLoggingIn: false,
    stompClient: null,
    stompUserId: null,
    onlineUsers: [],

    checkAuth: async () => {
        try {
            const res = await axiosInstance.get("/auth/check");
            if (!isSameId(get().authUser?.id, res.data?.id)) {
                authSessionVersion += 1;
            }
            set({ authUser: res.data })
        } catch (error) {
            logSafeFailure("Auth check failed", error);
            authSessionVersion += 1;
            set({ authUser: null })
        } finally {
            set({ isCheckingAuth: false })
        }
    },

    signup: async (data) => {
        set({ isSigningUp: true });
        try {
            const res = await axiosInstance.post("/auth/signup", data);
            authSessionVersion += 1;
            set({ authUser: res.data });

            toast.success("Account created successfully!");
            return res.data;
        } catch (error) {
            toast.error(error.response?.data?.message || "Signup failed");
            return null;
        } finally {
            set({ isSigningUp: false });
        }
    },

    login: async (data) => {
        set({ isLoggingIn: true });
        try {
            const res = await axiosInstance.post("/auth/login", data);
            authSessionVersion += 1;
            set({ authUser: res.data });

            toast.success("Logged in successfully");
        } catch (error) {
            toast.error(error?.response?.data?.message || error?.message || "Login failed");
        } finally {
            set({ isLoggingIn: false });
        }
    },

    logout: async () => {
        try {
            await axiosInstance.post("/auth/logout");
        } catch (error) {
            toast.error(error?.response?.data?.message || "Error logging out");
            logSafeFailure("Logout request failed", error);
            return;
        }

        authSessionVersion += 1;
        set({ authUser: null });
        try {
            await get().disconnectSocket();
        } catch {
            console.error("Logout completed, but STOMP cleanup reported an error");
        }
        toast.success("Logged out successfully");
    },

    updateProfile: async (data) => {
        const sessionVersion = authSessionVersion;
        const requestUserId = get().authUser?.id ?? null;
        const isCurrentSession = () => {
            if (sessionVersion !== authSessionVersion) return false;
            const currentUserId = get().authUser?.id ?? null;
            if (requestUserId == null && currentUserId == null) return true;
            return isSameId(requestUserId, currentUserId);
        };

        try {
            const res = await axiosInstance.put("/auth/update-profile", data);
            if (!isCurrentSession()) return null;
            set({ authUser: res.data });
            toast.success("Profile updated successfully");
            return res.data;
        } catch (error) {
            if (!isCurrentSession()) return null;
            logSafeFailure("Profile update failed", error);
            const msg = error?.response?.data?.message || error?.message || 'Update profile failed';
            toast.error(msg);
            return null;
        }
    },

    connectSocket: (createClient = (options) => new Client(options)) => {
        const authUserId = get().authUser?.id;
        if (authUserId == null) return Promise.resolve();

        const existingClient = get().stompClient;
        if (existingClient?.active && isSameId(get().stompUserId, authUserId)) {
            return Promise.resolve();
        }

        const generation = ++socketGeneration;
        unsubscribeActiveSubscriptions();
        set({ stompClient: null, stompUserId: null, onlineUsers: [] });

        const operation = socketLifecycle
            .catch(() => {
                console.error("Previous STOMP lifecycle operation failed");
            })
            .then(async () => {
                await deactivateClient(existingClient);
                if (generation !== socketGeneration || !isSameId(get().authUser?.id, authUserId)) return;

                let client;
                client = createClient({
                    brokerURL: getWebSocketUrl(),
                    reconnectDelay: RECONNECT_DELAY_MS,
                    heartbeatIncoming: 10000,
                    heartbeatOutgoing: 10000,
                    debug: () => {},
                    onConnect: () => {
                        if (get().stompClient !== client || !isSameId(get().authUser?.id, authUserId)) {
                            void deactivateClient(client);
                            return;
                        }
                        if (activeSubscriptions.length > 0) return;

                        const updateOnlineUsers = (frame) => {
                            const payload = parseStompPayload(frame, "presence");
                            if (payload === null) return;
                            try {
                                set({ onlineUsers: normalizeOnlineUserIds(payload) });
                            } catch {
                                console.error("Invalid presence payload from Spring");
                            }
                        };

                        activeSubscriptions = [
                            client.subscribe(PRESENCE_SNAPSHOT_DESTINATION, updateOnlineUsers),
                            client.subscribe(PRESENCE_TOPIC_DESTINATION, updateOnlineUsers),
                            client.subscribe(NEW_MESSAGE_DESTINATION, (frame) => {
                                const message = parseStompPayload(frame, "newMessage");
                                const authenticatedUserId = get().authUser?.id;
                                if (
                                    !message
                                    || !Number.isInteger(message.id)
                                    || !Number.isInteger(message.senderId)
                                    || !Number.isInteger(message.receiverId)
                                    || message.receiverId <= 0
                                    || !isSameId(message.receiverId, authenticatedUserId)
                                ) {
                                    console.error("Invalid newMessage payload from Spring");
                                    return;
                                }

                                dispatchRealtimeEvent("newMessage", message);
                            }),
                            client.subscribe(ARCHIVED_UPDATED_DESTINATION, (frame) => {
                                const update = parseStompPayload(frame, "archivedUpdated");
                                if (!update || !Array.isArray(update.archivedChats)) {
                                    console.error("Invalid archivedUpdated payload from Spring");
                                    return;
                                }

                                dispatchRealtimeEvent("archivedUpdated", update);
                            }),
                        ];
                    },
                    onWebSocketClose: () => {
                        if (get().stompClient === client) {
                            activeSubscriptions = [];
                            set({ onlineUsers: [] });
                        }
                    },
                    onWebSocketError: () => {
                        console.error("Spring WebSocket transport error");
                    },
                    onStompError: () => {
                        console.error("Spring STOMP broker error");
                    },
                });

                set({ stompClient: client, stompUserId: authUserId });
                try {
                    client.activate();
                } catch (error) {
                    if (get().stompClient === client) {
                        set({ stompClient: null, stompUserId: null, onlineUsers: [] });
                    }
                    void deactivateClient(client);
                    throw error;
                }
            });
        socketLifecycle = operation;
        return operation;
    },

    disconnectSocket: async () => {
        ++socketGeneration;
        const client = get().stompClient;
        unsubscribeActiveSubscriptions();
        set({ stompClient: null, stompUserId: null, onlineUsers: [] });
        const operation = socketLifecycle
            .catch(() => {
                console.error("Previous STOMP lifecycle operation failed");
            })
            .then(async () => {
                await deactivateClient(client);
            });
        socketLifecycle = operation;
        await operation;
    },


}))
let trackedAuthUserId = useAuthStore.getState().authUser?.id ?? null;
useAuthStore.subscribe((state) => {
    const nextAuthUserId = state.authUser?.id ?? null;
    if (isSameId(trackedAuthUserId, nextAuthUserId)) return;
    if (trackedAuthUserId == null && nextAuthUserId == null) return;
    trackedAuthUserId = nextAuthUserId;
    authSessionVersion += 1;
});

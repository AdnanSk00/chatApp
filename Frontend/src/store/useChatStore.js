import { create } from "zustand";
import { axiosInstance } from "../lib/axios.js";
import toast from "react-hot-toast";
import { useAuthStore } from "./useAuthStore.js";
import { appendIncomingMessage, mergeMessages, sortMessagesChronologically } from "../lib/realtimePayloads.js";
import { registerRealtimeHandler } from "../lib/realtimeEventHandlers.js";

let latestMessageRequest = 0;
let latestContactsRequest = 0;
let latestChatPartnersRequest = 0;
let chatSessionGeneration = 0;
let archiveMutationVersion = 0;
let contactsRequestPending = false;
let chatPartnersRequestPending = false;
let optimisticMessageSequence = 0;
const MAX_SEEN_MESSAGE_IDS = 500;
const seenMessageIds = new Set();
const pendingArchiveRefreshes = new Map();

function sameId(left, right) {
    return left != null && right != null && String(left) === String(right);
}

function getErrorMessage(error, fallback) {
    return error?.response?.data?.message || error?.message || fallback;
}

function logSafeFailure(label, error) {
    const status = error?.response?.status;
    if (Number.isInteger(status) && status >= 100 && status <= 599) {
        console.error(label, status);
        return;
    }
    console.error(label);
}

function hasSeenMessage(id) {
    const key = String(id);
    if (seenMessageIds.has(key)) return true;

    seenMessageIds.add(key);
    if (seenMessageIds.size > MAX_SEEN_MESSAGE_IDS) {
        seenMessageIds.delete(seenMessageIds.values().next().value);
    }
    return false;
}

function getArchiveEventKey(update) {
    if (!Array.isArray(update?.archivedChats)) return null;
    const archivedIds = [...new Set(update.archivedChats.map(String))].sort();
    return JSON.stringify(archivedIds);
}

export const useChatStore = create((set, get) => ({
    allContacts: [],
    chats: [],
    messages: [],
    messagesForUserId: null,
    activeTab: "chats",
    selectedUser: null,
    isUsersLoading: false,
    isMessagesLoading: false,
    isSoundEnabled: JSON.parse(localStorage.getItem("isSoundEnabled")) === true,


    toggleSound: () => {
        localStorage.setItem("isSoundEnabled", !get().isSoundEnabled)
        set({ isSoundEnabled: !get().isSoundEnabled })
    },

    resetChatState: () => {
        latestMessageRequest += 1;
        latestContactsRequest += 1;
        latestChatPartnersRequest += 1;
        chatSessionGeneration += 1;
        archiveMutationVersion += 1;
        contactsRequestPending = false;
        chatPartnersRequestPending = false;
        seenMessageIds.clear();
        pendingArchiveRefreshes.clear();
        set({
            allContacts: [],
            chats: [],
            messages: [],
            messagesForUserId: null,
            activeTab: "chats",
            selectedUser: null,
            isUsersLoading: false,
            isMessagesLoading: false,
        });
    },

    setActiveTab: (tab) => set({ activeTab: tab }),
    setSelectedUser: (selectedUser) => {
        const currentUser = get().selectedUser;
        if (selectedUser != null && sameId(currentUser?.id, selectedUser.id)) {
            set({ selectedUser });
            return;
        }

        latestMessageRequest += 1;
        set({
            selectedUser,
            messages: [],
            messagesForUserId: selectedUser?.id ?? null,
            isMessagesLoading: selectedUser != null,
        });
    },

    getAllContacts: async () => {
        const requestId = ++latestContactsRequest;
        contactsRequestPending = true;
        set({ isUsersLoading: true });
        try {
            const res = await axiosInstance.get("/messages/contacts");
            if (requestId === latestContactsRequest) {
                set({ allContacts: res.data });
            }
            return true;
        } catch (error) {
            if (requestId === latestContactsRequest) {
                toast.error(getErrorMessage(error, "Unable to load contacts"));
            }
            return false;
        } finally {
            if (requestId === latestContactsRequest) {
                contactsRequestPending = false;
                set({ isUsersLoading: false });
            }
        }
    },

    getMyChatPartners: async () => {
        const requestId = ++latestChatPartnersRequest;
        chatPartnersRequestPending = true;
        set({ isUsersLoading: true });
        try {
            const res = await axiosInstance.get("/messages/chats");
            if (requestId === latestChatPartnersRequest) {
                set({ chats: res.data });
            }
            return true;
        } catch (error) {
            if (requestId === latestChatPartnersRequest) {
                toast.error(getErrorMessage(error, "Unable to load chats"));
            }
            return false;
        } finally {
            if (requestId === latestChatPartnersRequest) {
                chatPartnersRequestPending = false;
                set({ isUsersLoading: false });
            }
        }
    },

    getMessagesByUserId: async (userId) => {
        if (!sameId(get().selectedUser?.id, userId)) return;
        const requestId = ++latestMessageRequest;
        set({ isMessagesLoading: true });
        try {
            const res = await axiosInstance.get(`/messages/${userId}`);
            if (requestId === latestMessageRequest && sameId(get().selectedUser?.id, userId)) {
                const currentMessages = sameId(get().messagesForUserId, userId) ? get().messages : [];
                set({
                    messages: mergeMessages(sortMessagesChronologically(res.data), currentMessages),
                    messagesForUserId: userId,
                });
            }
        } catch (error) {
            if (requestId === latestMessageRequest && sameId(get().selectedUser?.id, userId)) {
                toast.error(getErrorMessage(error, "Something went wrong"));
            }
        } finally {
            if (requestId === latestMessageRequest && sameId(get().selectedUser?.id, userId)) {
                set({ isMessagesLoading: false });
            }
        }
    },

    sendMessage: async (messageData) => {
        const { selectedUser } = get();
        const { authUser } = useAuthStore.getState();
        if (!selectedUser || !authUser) return;

        const sessionGeneration = chatSessionGeneration;
        const conversationUserId = selectedUser.id;
        const tempId = `temp-${Date.now()}-${++optimisticMessageSequence}`;

        const optimisticMessage = {
            id: tempId,
            senderId: authUser.id,
            receiverId: conversationUserId,
            text: messageData.text,
            image: messageData.image,
            createdAt: new Date().toISOString(),
            isOptimistic: true, // flag to identify optimistic messages (optional)
        };
        set((state) => ({
            messages: mergeMessages(state.messages, [optimisticMessage]),
            messagesForUserId: conversationUserId,
        }));

        try {
            const res = await axiosInstance.post(`/messages/send/${conversationUserId}`, messageData);
            if (sessionGeneration !== chatSessionGeneration) return;
            if (
                sameId(get().selectedUser?.id, conversationUserId)
                && sameId(get().messagesForUserId, conversationUserId)
            ) {
                set((state) => ({
                    messages: mergeMessages(
                        state.messages.filter((message) => message.id !== tempId),
                        [res.data],
                    ),
                }));
            }
            void get().getMyChatPartners();
        } catch (error) {
            if (sessionGeneration !== chatSessionGeneration) return;
            if (
                sameId(get().selectedUser?.id, conversationUserId)
                && sameId(get().messagesForUserId, conversationUserId)
            ) {
                set((state) => ({
                    messages: state.messages.filter((message) => message.id !== tempId),
                }));
            }
            toast.error(getErrorMessage(error, "Something went wrong"));
        }
    },

    handleIncomingMessage: (newMessage) => {
        const authUser = useAuthStore.getState().authUser;
        if (
            !authUser
            || !Number.isInteger(newMessage?.id)
            || newMessage.id <= 0
            || !Number.isInteger(newMessage.senderId)
            || !Number.isInteger(newMessage.receiverId)
            || newMessage.receiverId <= 0
            || !sameId(newMessage.receiverId, authUser.id)
        ) {
            return;
        }
        if (hasSeenMessage(newMessage.id)) return;

        const { selectedUser, messages, messagesForUserId } = get();
        if (!sameId(newMessage.senderId, selectedUser?.id)) {
            void get().getMyChatPartners();
            return;
        }
        if (!sameId(messagesForUserId, selectedUser.id)) return;

        const updatedMessages = appendIncomingMessage(
            messages,
            newMessage,
            selectedUser.id);
        if (updatedMessages === messages) return;

        set({ messages: updatedMessages });
        if (get().isSoundEnabled) {
            const notificationSound = new Audio("/sounds/notification.mp3");
            notificationSound.currentTime = 0;
            notificationSound.play().catch((error) => console.log("Audio play failed:", error));
        }
    },

    refreshAfterArchiveUpdate: async () => {
        if (useAuthStore.getState().authUser == null) return false;
        const sessionGeneration = chatSessionGeneration;
        archiveMutationVersion += 1;
        try {
            const contactsUpdated = await get().getAllContacts();
            if (sessionGeneration !== chatSessionGeneration || useAuthStore.getState().authUser == null) {
                return false;
            }
            const chatsUpdated = await get().getMyChatPartners();
            return contactsUpdated && chatsUpdated;
        } catch (error) {
            logSafeFailure("Archive notification refresh failed", error);
            return false;
        }
    },

    handleArchiveUpdate: (update) => {
        if (useAuthStore.getState().authUser == null) return Promise.resolve(false);
        const key = getArchiveEventKey(update);
        if (key === null) {
            pendingArchiveRefreshes.clear();
            archiveMutationVersion += 1;
            return get().refreshAfterArchiveUpdate();
        }

        if (pendingArchiveRefreshes.has(key)) return pendingArchiveRefreshes.get(key);
        pendingArchiveRefreshes.clear();
        archiveMutationVersion += 1;

        const sessionGeneration = chatSessionGeneration;
        let refresh;
        refresh = Promise.resolve()
            .then(() => {
                if (sessionGeneration !== chatSessionGeneration || useAuthStore.getState().authUser == null) {
                    return false;
                }
                return get().refreshAfterArchiveUpdate();
            })
            .catch((error) => {
                logSafeFailure("Archive notification refresh failed", error);
                return false;
            })
            .finally(() => {
                if (pendingArchiveRefreshes.get(key) === refresh) {
                    pendingArchiveRefreshes.delete(key);
                }
            });
        pendingArchiveRefreshes.set(key, refresh);
        return refresh;
    },

    archiveUser: async (userId) => {
        const sessionGeneration = chatSessionGeneration;
        const mutationVersion = ++archiveMutationVersion;
        try {
            const res = await axiosInstance.post(`/users/${userId}/archive`);
            if (sessionGeneration !== chatSessionGeneration) return;
            if (mutationVersion === archiveMutationVersion && !contactsRequestPending && !chatPartnersRequestPending) {
                const archived = (res.data.archivedChats || []).map((v) => Number(v));

                // update chats and contacts locally based on the returned archived ids
                set((state) => ({
                    chats: state.chats.map((c) => ({ ...c, isArchived: archived.includes(Number(c.id)) })),
                    allContacts: state.allContacts.map((c) => ({ ...c, isArchived: archived.includes(Number(c.id)) })),
                }));
            } else {
                void get().refreshAfterArchiveUpdate();
            }

            toast.success('Chat archived');
        } catch (error) {
            if (sessionGeneration !== chatSessionGeneration) return;
            logSafeFailure('Archive failed', error);
            toast.error(error.response?.data?.message || 'Archive failed');
        }
    },

    unarchiveUser: async (userId) => {
        const sessionGeneration = chatSessionGeneration;
        const mutationVersion = ++archiveMutationVersion;
        try {
            const res = await axiosInstance.post(`/users/${userId}/unarchive`);
            if (sessionGeneration !== chatSessionGeneration) return;
            if (mutationVersion === archiveMutationVersion && !contactsRequestPending && !chatPartnersRequestPending) {
                const archived = (res.data.archivedChats || []).map((v) => Number(v));

                set((state) => ({
                    chats: state.chats.map((c) => ({ ...c, isArchived: archived.includes(Number(c.id)) })),
                    allContacts: state.allContacts.map((c) => ({ ...c, isArchived: archived.includes(Number(c.id)) })),
                }));
            } else {
                void get().refreshAfterArchiveUpdate();
            }

            toast.success('Chat unarchived');
        } catch (error) {
            if (sessionGeneration !== chatSessionGeneration) return;
            logSafeFailure('Unarchive failed', error);
            toast.error(error.response?.data?.message || 'Unarchive failed');
        }
    },
}));

let activeAuthUserId = useAuthStore.getState().authUser?.id ?? null;

useAuthStore.subscribe((state) => {
    const nextAuthUserId = state.authUser?.id ?? null;
    if (sameId(activeAuthUserId, nextAuthUserId)) return;
    if (activeAuthUserId == null && nextAuthUserId == null) return;
    activeAuthUserId = nextAuthUserId;
    useChatStore.getState().resetChatState();
});

registerRealtimeHandler("newMessage", (message) => {
    useChatStore.getState().handleIncomingMessage(message);
});

registerRealtimeHandler("archivedUpdated", (update) => {
    return useChatStore.getState().handleArchiveUpdate(update);
});

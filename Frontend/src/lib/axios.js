import axios from "axios";
import { buildWebSocketUrl } from "./realtimePayloads.js";

export const API_BASE_URL = import.meta.env?.VITE_API_BASE_URL || "/api";

export const axiosInstance = axios.create({
  baseURL: API_BASE_URL,
  withCredentials: true,
});

export function getWebSocketUrl() {
  return buildWebSocketUrl(API_BASE_URL, window.location.origin);
}
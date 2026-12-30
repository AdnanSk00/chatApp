import assert from "node:assert/strict";
import test from "node:test";
import { axiosInstance } from "../src/lib/axios.js";

test("shared API client sends browser credentials", () => {
  assert.equal(axiosInstance.defaults.withCredentials, true);
});

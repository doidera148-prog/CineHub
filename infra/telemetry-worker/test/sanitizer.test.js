import test from "node:test";
import assert from "node:assert/strict";
import { cleanText } from "../src/index.js";

test("removes URLs, magnets, IPs and long hashes", () => {
  const value = cleanText("falha https://private.example/path magnet:?xt=urn:btih:abc 192.168.1.5 0123456789abcdef0123456789abcdef01234567");
  assert.equal(value, "falha [url] [magnet] [ip] [hash]");
});

test("redacts credential-like values", () => {
  assert.equal(cleanText("token=abc123 password:secret"), "token=[redacted] password=[redacted]");
});

test("bounds message length", () => {
  assert.equal(cleanText("x".repeat(1000)).length, 240);
});


test("redacts bearer tokens, JWTs and expanded credential names", () => {
  const value = cleanText("Authorization: Bearer abc.def-123 token=secret access_token=xyz client-secret:topsecret");
  assert.equal(value, "Authorization=[redacted] Bearer [redacted] token=[redacted] access_token=[redacted] client-secret=[redacted]");
});

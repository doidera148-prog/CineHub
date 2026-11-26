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

test("redacts complete authorization and cookie header values", () => {
  const value = cleanText("Authorization: Bearer private-access-token\nCookie: session=private; theme=dark\nSet-Cookie: sid=secret; HttpOnly");
  assert.equal(value, "Authorization=[redacted] Cookie=[redacted] Set-Cookie=[redacted]");
});

test("redacts SHA-256 v2 hashes and session-like parameters", () => {
  const hash = "0123456789abcdef".repeat(4);
  assert.equal(cleanText(`v2 hash ${hash} session=private csrf=secret`), "v2 hash [hash] session=[redacted] csrf=[redacted]");
});

import assert from "node:assert/strict";
import test from "node:test";
import { PublishSessionApi } from "../api/publish-session-api.js";

test("confirmation uses the Workflow endpoint", async () => {
  let request;
  globalThis.fetch = async (url, options) => {
    request = { url, options };
    return { ok: true, async json() { return { status: "CONFIRMED" }; } };
  };

  const api = new PublishSessionApi("http://localhost:8088/", "demo-user");
  await api.confirm("opaque-token", "https://xiaohongshu.com/post/1");

  assert.equal(request.url, "http://localhost:8088/api/blogger-workflow/publish-sessions/opaque-token/confirmed");
  assert.equal(request.options.headers["X-Bot-User-Id"], "demo-user");
  assert.deepEqual(JSON.parse(request.options.body), { postUrl: "https://xiaohongshu.com/post/1" });
});

test("failure reporting uses the Workflow endpoint", async () => {
  let request;
  globalThis.fetch = async (url, options) => {
    request = { url, options };
    return { ok: true, async json() { return { status: "FAILED" }; } };
  };

  const api = new PublishSessionApi("http://localhost:8088", "demo-user");
  await api.fail("opaque-token", "USER_REPORTED_FAILURE", "页面未适配");

  assert.equal(request.url, "http://localhost:8088/api/blogger-workflow/publish-sessions/opaque-token/failed");
  assert.deepEqual(JSON.parse(request.options.body), {
    code: "USER_REPORTED_FAILURE",
    message: "页面未适配"
  });
});

test("rejects non-local backend origins", () => {
  assert.throws(
    () => new PublishSessionApi("https://example.invalid", "demo-user"),
    /演示环境后端地址/
  );
});

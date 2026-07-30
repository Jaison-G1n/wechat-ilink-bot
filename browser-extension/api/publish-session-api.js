const ALLOWED_BACKEND_ORIGINS = new Set([
  "http://localhost:8088",
  "http://127.0.0.1:8088"
]);

export class PublishSessionApi {
  constructor(baseUrl, userId) {
    const parsed = new URL(baseUrl);
    if (!ALLOWED_BACKEND_ORIGINS.has(parsed.origin)) {
      throw new Error("演示环境后端地址必须是 http://localhost:8088 或 http://127.0.0.1:8088");
    }
    this.baseUrl = parsed.origin;
    this.userId = userId;
  }
  async request(path, options = {}) {
    const response = await fetch(`${this.baseUrl}${path}`, { ...options, headers: { "X-Bot-User-Id": this.userId, "Content-Type": "application/json", ...(options.headers || {}) } });
    if (!response.ok) throw new Error(await response.text());
    return response.json();
  }
  getDraft(token) { return this.request(`/api/publish-sessions/${encodeURIComponent(token)}/draft`); }
  markStarted(token) { return this.request(`/api/publish-sessions/${encodeURIComponent(token)}/started`, { method: "POST" }); }
  confirm(token, postUrl) { return this.request(`/api/blogger-workflow/publish-sessions/${encodeURIComponent(token)}/confirmed`, { method: "POST", body: JSON.stringify({ postUrl }) }); }
  fail(token, code, message) { return this.request(`/api/blogger-workflow/publish-sessions/${encodeURIComponent(token)}/failed`, { method: "POST", body: JSON.stringify({ code, message }) }); }
}

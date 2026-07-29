export class PublishSessionApi {
  constructor(baseUrl, userId) { this.baseUrl = baseUrl.replace(/\/$/, ""); this.userId = userId; }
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

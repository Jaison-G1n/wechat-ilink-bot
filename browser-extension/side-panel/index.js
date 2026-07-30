import { PublishSessionApi } from "../api/publish-session-api.js";

let currentDraft = null;
let sessionClosed = false;
const DEFAULT_BASE_URL = "http://localhost:8088";

const value = (id) => document.getElementById(id).value.trim();
const status = (text) => { document.getElementById("status").textContent = text; };
const api = () => new PublishSessionApi(value("baseUrl"), value("userId"));

void loadSettings();
document.getElementById("baseUrl").addEventListener("change", () => {
  void chrome.storage.local.set({ baseUrl: value("baseUrl") });
});

async function loadSettings() {
  const settings = await chrome.storage.local.get({ baseUrl: DEFAULT_BASE_URL });
  document.getElementById("baseUrl").value = settings.baseUrl;
}

document.getElementById("load").onclick = async () => {
  let sessionReady = false;
  try {
    const token = value("token");
    currentDraft = await api().getDraft(token);
    await api().markStarted(token);
    sessionReady = true;
    sessionClosed = false;
    document.getElementById("confirm").disabled = false;
    document.getElementById("preview").value = `${currentDraft.title}\n\n${currentDraft.content}\n\n${currentDraft.topics.map((topic) => `#${topic}`).join(" ")}`;
    renderMedia(currentDraft);
    const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
    const result = await chrome.tabs.sendMessage(tab.id, { type: "FILL_DRAFT", draft: currentDraft });
    if (result?.success) {
      const warning = result.failedTopics?.length
        ? `话题 ${result.failedTopics.join("、")} 未确认写入，请手动检查。`
        : "";
      status(`自动填充完成（${result.topicsWritten ?? 0}/${result.topicsRequested ?? 0} 个话题）。${warning}仍可复制文案、下载素材并手动发布。`);
    } else {
      status(`自动填充未完成：${result?.message || result?.reason || "页面未适配"}。会话仍有效，可复制文案、下载素材并手动发布。`);
    }
  } catch (error) {
    status(sessionReady
      ? `自动填充失败：${error.message}。会话仍有效，可手动完成发布。`
      : `读取发布会话失败：${error.message}。请检查用户 ID、Token 和后端地址。`);
  }
};

document.getElementById("copy").onclick = () => navigator.clipboard.writeText(document.getElementById("preview").value);

document.getElementById("downloadAll").onclick = async () => {
  if (!currentDraft?.mediaUrls?.length) return;
  const button = document.getElementById("downloadAll");
  button.disabled = true;
  try {
    await requestMediaOrigins(currentDraft.mediaUrls);
    const failures = [];
    for (const [index, mediaUrl] of currentDraft.mediaUrls.entries()) {
      try {
        await chrome.downloads.download({
          url: mediaUrl,
          filename: mediaFileName(currentDraft.draftId, index, mediaUrl),
          conflictAction: "uniquify",
          saveAs: false
        });
      } catch (error) {
        failures.push(index + 1);
      }
    }
    status(failures.length === 0
      ? `已下载 ${currentDraft.mediaUrls.length} 张素材，请按列表顺序手动上传。`
      : `素材 ${failures.join("、")} 下载失败，其余素材已提交下载。`);
  } catch (error) {
    status(`下载失败：${error.message}`);
  } finally {
    button.disabled = false;
  }
};

document.getElementById("confirm").onclick = async () => {
  if (sessionClosed) { status("该发布会话已标记失败，请重新创建发布会话。 "); return; }
  try {
    await api().confirm(value("token"), value("postUrl"));
    status("发布结果已回传。");
  } catch (error) {
    status(`回传失败：${error.message}`);
  }
};

document.getElementById("reportFailure").onclick = async () => {
  const message = value("failureMessage") || "用户报告发布页面不适配或发布失败";
  try {
    await reportFailure("USER_REPORTED_FAILURE", message);
    status("失败原因已回传，请重新创建发布会话后再试。");
  } catch (error) {
    status(`失败回传失败：${error.message}`);
  }
};

async function reportFailure(code, message) {
  if (!value("token")) throw new Error("请先填写发布会话 Token");
  await api().fail(value("token"), code, message);
  sessionClosed = true;
  document.getElementById("confirm").disabled = true;
}

function renderMedia(draft) {
  const section = document.getElementById("mediaSection");
  const list = document.getElementById("mediaList");
  list.replaceChildren();
  for (const [index, mediaUrl] of draft.mediaUrls.entries()) {
    const item = document.createElement("li");
    const link = document.createElement("a");
    link.href = mediaUrl;
    link.target = "_blank";
    link.rel = "noreferrer";
    link.textContent = `${String(index + 1).padStart(2, "0")} - ${index === 0 ? "封面候选" : "内容素材"}`;
    item.append(link);
    list.append(item);
  }
  section.hidden = draft.mediaUrls.length === 0;
}

async function requestMediaOrigins(mediaUrls) {
  const origins = [...new Set(mediaUrls.map((mediaUrl) => {
    const url = new URL(mediaUrl);
    if (url.protocol !== "https:" && url.protocol !== "http:") throw new Error("素材地址必须使用 HTTP 或 HTTPS");
    return `${url.origin}/*`;
  }))];
  const granted = await chrome.permissions.request({ origins });
  if (!granted) throw new Error("未获得素材下载站点访问权限");
}

function mediaFileName(draftId, index, mediaUrl) {
  const sourcePath = new URL(mediaUrl).pathname;
  const extension = sourcePath.match(/\.(png|jpe?g|webp)$/i)?.[0]?.toLowerCase() || ".jpg";
  const safeDraftId = draftId.replace(/[^a-zA-Z0-9_-]/g, "_");
  return `health-blogger-materials/${safeDraftId}/${String(index + 1).padStart(2, "0")}-material${extension}`;
}

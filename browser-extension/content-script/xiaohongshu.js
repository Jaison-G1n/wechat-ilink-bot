chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  if (message.type !== "FILL_DRAFT") return;
  try {
    sendResponse(fillDraft(message.draft));
  } catch (error) {
    sendResponse({ success: false, reason: "PAGE_ADAPTER_ERROR", message: error.message });
  }
});

function fillDraft(draft) {
  const title = findTitleInput();
  const content = findContentInput();
  if (!title || !content) return { success: false, reason: "PAGE_ADAPTER_NOT_FOUND" };

  setValue(title, draft.title);
  setValue(content, draft.content);
  const topics = normalizeTopics(draft.topics);
  const topicInput = findTopicInput();
  if (topicInput) {
    topics.forEach((topic) => addTopic(topicInput, topic));
    return { success: true, topicMode: "INPUT" };
  }

  // Some creator versions have no separate topic widget. Preserve the draft text and append only missing tags.
  appendMissingTopics(content, topics);
  return { success: true, topicMode: "CONTENT_FALLBACK" };
}

function isVisible(element) { return Boolean(element) && element.getClientRects().length > 0; }
function visible(selector) { return [...document.querySelectorAll(selector)].filter(isVisible); }
function editable(element) { return !element.disabled && !element.readOnly; }

function findTitleInput() {
  return document.querySelector("input[placeholder*='标题'], textarea[placeholder*='标题']")
    || visible("input[type='text'], input:not([type])").find(editable);
}

function findContentInput() {
  return document.querySelector("textarea[placeholder*='正文'], [contenteditable='true']")
    || [...visible("textarea, [contenteditable='true']")]
      .filter(editable)
      .sort((left, right) => right.getBoundingClientRect().height - left.getBoundingClientRect().height)[0];
}

function findTopicInput() {
  return document.querySelector("input[placeholder*='话题'], input[placeholder*='标签'], textarea[placeholder*='话题']")
    || visible("input").find((element) => editable(element) && /话题|标签/.test(element.getAttribute("aria-label") || ""));
}

function setValue(element, value) {
  element.focus();
  if (element.isContentEditable) {
    element.textContent = value;
  } else {
    const prototype = element instanceof HTMLTextAreaElement
      ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    Object.getOwnPropertyDescriptor(prototype, "value").set.call(element, value);
  }
  ["input", "change", "blur"].forEach((type) => element.dispatchEvent(new Event(type, { bubbles: true })));
}

function addTopic(element, topic) {
  setValue(element, topic);
  element.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", code: "Enter", bubbles: true }));
  element.dispatchEvent(new KeyboardEvent("keyup", { key: "Enter", code: "Enter", bubbles: true }));
}

function appendMissingTopics(content, topics) {
  const current = content.isContentEditable ? content.textContent : content.value;
  const missing = topics.filter((topic) => !current.includes(`#${topic}`));
  if (missing.length > 0) setValue(content, `${current.trim()}\n\n${missing.map((topic) => `#${topic}`).join(" ")}`);
}

function normalizeTopics(topics) {
  return [...new Set((topics || [])
    .map((topic) => String(topic).trim().replace(/^#+/, ""))
    .filter(Boolean))];
}

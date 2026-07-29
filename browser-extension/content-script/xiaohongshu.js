chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  if (message.type !== "FILL_DRAFT") return;
  const isVisible = (element) => element && element.getClientRects().length > 0;
  const visible = (selector) => [...document.querySelectorAll(selector)].filter(isVisible);
  const title = document.querySelector("input[placeholder*='标题'], textarea[placeholder*='标题']")
    || visible("input[type='text'], input:not([type])").find((element) => !element.disabled);
  const content = document.querySelector("textarea[placeholder*='正文'], [contenteditable='true']")
    || [...visible("textarea, [contenteditable='true']")]
      .filter((element) => !element.disabled && !element.readOnly)
      .sort((left, right) => right.getBoundingClientRect().height - left.getBoundingClientRect().height)[0];
  if (!title || !content) { sendResponse({ success: false, reason: "PAGE_ADAPTER_NOT_FOUND" }); return; }
  title.focus(); title.value = message.draft.title; title.dispatchEvent(new Event("input", { bubbles: true }));
  content.focus(); if (content.isContentEditable) content.textContent = message.draft.content; else content.value = message.draft.content;
  content.dispatchEvent(new Event("input", { bubbles: true }));
  sendResponse({ success: true });
});

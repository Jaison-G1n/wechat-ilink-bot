import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import vm from "node:vm";

const source = await readFile(new URL("../content-script/xiaohongshu.js", import.meta.url), "utf8");

class FakeInput {
  constructor(value = "") {
    this._value = value;
    this.disabled = false;
    this.readOnly = false;
    this.isContentEditable = false;
    this.events = [];
  }
  focus() {}
  dispatchEvent(event) { this.events.push(event.type); }
  getClientRects() { return [{ width: 100, height: 30 }]; }
  getBoundingClientRect() { return { height: 30 }; }
  getAttribute(name) { return name === "placeholder" ? "" : null; }
}

class FakeTextArea extends FakeInput {}

Object.defineProperty(FakeInput.prototype, "value", {
  get() { return this._value; },
  set(value) { this._value = value; }
});
Object.defineProperty(FakeTextArea.prototype, "value", {
  get() { return this._value; },
  set(value) { this._value = value; }
});

function loadAdapter({ title, content } = {}) {
  let listener;
  const document = {
    querySelector(selector) {
      return this.querySelectorAll(selector)[0] || null;
    },
    querySelectorAll(selector) {
      if (selector.includes("话题") || selector.includes("标签")) return [];
      if (selector.includes("标题")) return title ? [title] : [];
      if (selector.includes("正文") || selector.includes("内容")) return content ? [content] : [];
      if (selector.includes("textarea") || selector.includes("contenteditable") || selector.includes("role='textbox'") || selector.includes("ql-editor")) {
        return content ? [content] : [];
      }
      if (selector.includes("input")) return title ? [title] : [];
      return [];
    },
    createRange() {
      return { selectNodeContents() {} };
    },
    execCommand() { return false; }
  };
  const context = {
    chrome: { runtime: { onMessage: { addListener(callback) { listener = callback; } } } },
    document,
    window: { getSelection: () => ({ removeAllRanges() {}, addRange() {} }) },
    Event: class Event { constructor(type, init) { this.type = type; this.init = init; } },
    InputEvent: class InputEvent extends Event {},
    KeyboardEvent: class KeyboardEvent extends Event {},
    HTMLInputElement: FakeInput,
    HTMLTextAreaElement: FakeTextArea,
    setTimeout,
    clearTimeout,
    console
  };
  vm.runInNewContext(source, context, { filename: "xiaohongshu.js" });
  return { context, send(message) {
    return new Promise((resolve) => listener(message, {}, resolve));
  } };
}

test("fills visible title and body inputs and emits input events", async () => {
  const title = new FakeInput();
  const content = new FakeTextArea();
  const adapter = loadAdapter({ title, content });

  const result = await adapter.send({
    type: "FILL_DRAFT",
    draft: { title: "减脂晚餐", content: "番茄炒蛋", topics: [] }
  });

  assert.equal(result.success, true);
  assert.equal(title.value, "减脂晚餐");
  assert.equal(content.value, "番茄炒蛋");
  assert.ok(title.events.includes("input"));
  assert.ok(content.events.includes("input"));
});

test("returns an actionable message before the editor is created", async () => {
  const adapter = loadAdapter();
  const result = await adapter.send({
    type: "FILL_DRAFT",
    draft: { title: "减脂晚餐", content: "番茄炒蛋", topics: [] }
  });

  assert.equal(result.success, false);
  assert.equal(result.reason, "PAGE_ADAPTER_NOT_READY");
  assert.equal(result.message, "小红书编辑器尚未出现，请先上传至少一张图片，完成上传后再次点击读取并填充。");
});

import fs from "node:fs/promises";

async function loadSilk() {
  const mod = await import("silk-wasm");
  if (typeof mod.encode === "function") {
    return { encode: mod.encode, decode: mod.decode };
  }
  if (mod.default && typeof mod.default.encode === "function") {
    return { encode: mod.default.encode, decode: mod.default.decode };
  }
  if (typeof mod.init === "function") {
    const api = await mod.init();
    return { encode: api.encode, decode: api.decode };
  }
  throw new Error("silk-wasm encode API not found");
}

async function main() {
  const [command, inputPath, outputPath] = process.argv.slice(2);
  if (!command || !inputPath || !outputPath) {
    throw new Error("usage: node silk-codec.mjs <encode|decode> <input> <output>");
  }

  const input = await fs.readFile(inputPath);
  const silk = await loadSilk();
  if (command === "encode") {
    const encoded = await silk.encode(input);
    await fs.writeFile(outputPath, Buffer.from(encoded));
    return;
  }
  if (command === "decode") {
    if (typeof silk.decode !== "function") {
      throw new Error("silk-wasm decode API not found");
    }
    const decoded = await silk.decode(input);
    await fs.writeFile(outputPath, Buffer.from(decoded));
    return;
  }
  throw new Error(`unknown command: ${command}`);
}

main().catch((error) => {
  console.error(error?.stack || error?.message || String(error));
  process.exit(1);
});

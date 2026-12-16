// Web deployers: copies the Olive guided tour into the production build so it is served at /tour.
import { cp, rm } from "node:fs/promises";
import { existsSync } from "node:fs";
import { fileURLToPath } from "node:url";

const source = fileURLToPath(new URL("../../website/olive-tour", import.meta.url));
const target = fileURLToPath(new URL("../dist/tour", import.meta.url));

if (!existsSync(source)) {
  // The server also falls back to the repository copy, so a missing source is not fatal.
  console.warn(`Guided tour not found at ${source}; /tour will not be served from dist.`);
} else {
  await rm(target, { recursive: true, force: true });
  await cp(source, target, { recursive: true });
  console.log("Guided tour copied to dist/tour");
}

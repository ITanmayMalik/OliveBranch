// Web developers: prepares icon assets used by the cover pages.
import sharp from "sharp";
import { mkdir, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
const paths = {
  olive:
    '<path d="M65 191C100 136 151 102 199 68M104 145C76 146 64 119 71 100C94 105 112 121 104 145ZM142 111C121 94 131 66 146 58C161 78 159 98 142 111ZM127 126C148 116 171 126 178 145C154 152 136 146 127 126Z"/> <ellipse cx="108" cy="172" rx="13" ry="18"/>',
};
// Little Grove: a tree built from game tiles, with one gold tile.
const tile = (x, y, fill, width = 44, height = 44, round = 12) =>
  `<rect x="${x}" y="${y}" width="${width}" height="${height}" rx="${round}" fill="${fill}"/>`;
const tileTree = [
  tile(106, 38, "#5fb236"),
  tile(80.5, 89, "#1f6b34"), tile(131.5, 89, "#5fb236"),
  tile(55, 140, "#1f6b34"), tile(106, 140, "#f2b544"), tile(157, 140, "#1f6b34"),
  tile(117, 191, "#12402a", 22, 30, 8),
].join("");
const drawing = (content) => `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256">${content}</svg>`;
const icons = {
  olive: drawing(`<rect width="256" height="256" fill="#435d35"/><g color="#f5f5e8" fill="currentColor" stroke-linecap="round" stroke-linejoin="round">${paths.olive}</g>`),
  game: drawing(`<rect width="256" height="256" fill="#eff7e2"/>${tileTree}`),
};
await mkdir(new URL("../public/icons/", import.meta.url), { recursive: true });
for (const [name, svg] of Object.entries(icons)) {
  for (const size of [192, 512])
    await sharp(Buffer.from(svg))
      .resize(size, size)
      .png()
      .toFile(
        fileURLToPath(
          new URL(`../public/icons/${name}-${size}.png`, import.meta.url),
        ),
      );
  await writeFile(new URL(`../public/icons/${name}.svg`, import.meta.url), svg);
}

import { expect, it } from "vitest";
import { cleanInviteCode, groupedInviteCode, isInviteCode, spokenInviteCode } from "./FriendInviteCode";

it("reads eight digit codes typed with spaces or dashes, or pasted as a link", () => {
  for (const typed of ["12345678", " 1234 5678\n", "1234-5678", "12 34 – 56 78", "\u200E1234 5678\u200E",
    "https://yourolivebranch.ca/get/?invite=12345678", "Join me: https://yourolivebranch.ca/get/?invite=12345678 today"])
    expect(cleanInviteCode(typed)).toBe("12345678");
});

it("keeps older longer codes, including their dashes", () => {
  expect(cleanInviteCode(" aB3-_xYz90-QwErT ")).toBe("aB3-_xYz90-QwErT");
  expect(isInviteCode("aB3-_xYz90-QwErT")).toBe(true);
  expect(isInviteCode("1234567")).toBe(false);
  expect(isInviteCode("<script>")).toBe(false);
});

it("accepts new 6 to 8 character codes and keeps their case", () => {
  for (const code of ["aB3dE4", "aB3dE4f", "aB3dE4fG"]) {
    for (const typed of [code, ` ${code.slice(0, 3)} ${code.slice(3)}\n`, `\u200B${code}\uFEFF`,
      `Join me: https://yourolivebranch.ca/get/?invite=${code} today`])
      expect(cleanInviteCode(typed)).toBe(code);
    expect(isInviteCode(code)).toBe(true);
    expect(groupedInviteCode(code)).toBe(code);
    expect(spokenInviteCode(code)).toBe(code.split("").join(" "));
  }
  for (const code of ["aB3dE", "abcde4", "ABCDE4", "aBcDeF", "aB3-E4", "aB3_E4f", "a".repeat(33)])
    expect(isInviteCode(code)).toBe(false);
});

it("groups only eight digit codes for reading", () => {
  expect(groupedInviteCode("01234567")).toBe("0123 4567");
  expect(groupedInviteCode("OldCode1")).toBe("OldCode1");
  expect(spokenInviteCode("0123")).toBe("0 1 2 3");
});

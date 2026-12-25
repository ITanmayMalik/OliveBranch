// Safe-app users: province names, and the support lines closest to the address in a profile.
import type { Profile } from "../../../domain/DomainModels";
import type resources from "../../../domain/hotline-resources.json";

export type HelpLine = (typeof resources)[number];

export const regions: Record<string, string> = {
  AB: "Alberta",
  BC: "British Columbia",
  MB: "Manitoba",
  NB: "New Brunswick",
  NL: "Newfoundland and Labrador",
  NS: "Nova Scotia",
  NT: "Northwest Territories",
  NU: "Nunavut",
  ON: "Ontario",
  PE: "Prince Edward Island",
  QC: "Quebec",
  SK: "Saskatchewan",
  YT: "Yukon",
};

export const searchText = (value: string) =>
  value.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase().trim();

export function homeRegionOf(profile: Profile | null): string {
  const address = searchText(profile?.address?.province || profile?.region || "");
  return Object.keys(regions).find((code) =>
    address === searchText(code) || address === searchText(regions[code]),
  ) ?? "";
}

/** Phone lines in the person's province, with their own city first. */
export function nearbyLines(lines: HelpLine[], profile: Profile | null, count: number): HelpLine[] {
  const region = homeRegionOf(profile);
  if (!region) return [];
  const city = searchText(profile?.address?.city || "");
  const near = (line: HelpLine) => Number(Boolean(city) && searchText(line.city) === city);
  return lines
    .filter((line) => line.region === region && line.group === "Hotlines" && line.phone)
    .sort((first, second) => near(second) - near(first))
    .slice(0, count);
}

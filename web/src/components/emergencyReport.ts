// Identifies generated emergency report PDFs and formats timestamps in the page language.
export const EMERGENCY_PDF_LABEL = "Emergency PDF";

export function isEmergencyReport(name: string, mimeType?: string): boolean {
  const cleanName = name.trim().toLowerCase();
  if (!cleanName.startsWith("emergency-report-") || !cleanName.endsWith(".pdf")) {
    return false;
  }
  if (mimeType) {
    const cleanMime = mimeType.toLowerCase().split(";", 1)[0].trim();
    if (cleanMime && cleanMime !== "application/pdf" && cleanMime !== "application/octet-stream") {
      return false;
    }
  }
  return true;
}

export function pageLocale(): string | undefined {
  if (typeof document !== "undefined") {
    const lang = document.documentElement?.lang?.trim();
    if (lang) return lang;
  }
  return undefined;
}

export function formatEmergencyDateTime(timestamp: number, locale?: string): string {
  if (!Number.isFinite(timestamp) || timestamp <= 0) return "";
  const resolvedLocale = locale ?? pageLocale();
  try {
    return new Date(timestamp).toLocaleString(resolvedLocale, {
      dateStyle: "medium",
      timeStyle: "short",
    });
  } catch {
    return new Date(timestamp).toLocaleString(undefined, {
      dateStyle: "medium",
      timeStyle: "short",
    });
  }
}

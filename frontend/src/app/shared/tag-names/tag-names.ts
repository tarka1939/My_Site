/**
 * The tag names in a comma-separated box, as they will be sent: "dsp, , " is one tag, and " , " is
 * none. Shared by the project form and the proposal review page, so one box means one thing.
 */
export function parseTags(raw: string): string[] {
  return raw
    .split(',')
    .map((t) => t.trim())
    .filter((t) => t.length > 0);
}

/**
 * Campaign types (S3-24): what a campaign is sorted by in the list, any number per campaign. The name is the
 * identity, compared without case, and the limits are the backend's (CampaignTypeNames).
 */
export const TYPE_MAX_LENGTH = 40;
export const MAX_TYPES = 10;

const same = (a: string, b: string) => a.toLowerCase() === b.toLowerCase();

/** A typed name as it is stored: trimmed, with single spaces inside. */
export function cleanType(text: string): string {
  return text.trim().replace(/\s+/g, ' ');
}

/** Every type that can be ticked: the ones that exist plus the ones just added here, in alphabetical order. */
export function typeOptions(known: readonly string[], chosen: readonly string[]): string[] {
  const added = chosen.filter((name) => !known.some((existing) => same(existing, name)));
  return [...known, ...added].sort((a, b) =>
    a.localeCompare(b, undefined, { sensitivity: 'base' }),
  );
}

/**
 * The chosen types after a name was typed. A name that exists in another spelling picks the existing type instead
 * of adding a second one; one that is chosen already changes nothing.
 *
 * @returns null when the campaign already has as many types as it may have
 */
export function withTypedType(
  chosen: readonly string[],
  known: readonly string[],
  typed: string,
): string[] | null {
  const name = cleanType(typed);
  if (!name || chosen.some((existing) => same(existing, name))) {
    return [...chosen];
  }
  if (chosen.length >= MAX_TYPES) {
    return null;
  }
  return [...chosen, known.find((existing) => same(existing, name)) ?? name];
}

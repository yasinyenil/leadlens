/**
 * Marker colour by score (docs/11). A function of its own so it can be tested without a map, and so the day the
 * scoring of S2-06 arrives there is one place to change.
 *
 * Every lead scores 0 today, which is why "not scored" is a colour of its own rather than the bottom of the scale:
 * grey says "we do not know", red would say "we looked and it is bad".
 */
export function markerClass(score: number): string {
  if (score >= 70) {
    return 'lead-marker--high';
  }
  if (score >= 40) {
    return 'lead-marker--mid';
  }
  return score > 0 ? 'lead-marker--low' : '';
}

/**
 * Colour band of a score (docs/11), shared by the map markers and the score badge (S2-06).
 *
 * 0 gets no band: on the map a lead that was never scored stays grey, because grey says "we do not know" and red
 * would say "we looked and it is bad".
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

// Turns the raw Nominatim responses in scripts/.regions-raw/ into one simplified FeatureCollection.
// Ramer–Douglas–Peucker per ring, tolerance in degrees (0.01 deg ~ 1.1 km at 51 deg N), so no GDAL is needed.
import { readFileSync, writeFileSync, readdirSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const rawDir = join(here, '.regions-raw');
const out = process.argv[2] ?? join(here, '..', 'backend', 'src', 'main', 'resources', 'regions-de.geojson');
const tolerance = Number(process.argv[3] ?? 0.01);

const perpendicularDistance = ([x, y], [x1, y1], [x2, y2]) => {
  const dx = x2 - x1;
  const dy = y2 - y1;
  if (dx === 0 && dy === 0) return Math.hypot(x - x1, y - y1);
  return Math.abs(dy * x - dx * y + x2 * y1 - y2 * x1) / Math.hypot(dx, dy);
};

const simplifyRing = (points, eps) => {
  if (points.length < 3) return points;
  let maxDistance = 0;
  let index = 0;
  for (let i = 1; i < points.length - 1; i++) {
    const distance = perpendicularDistance(points[i], points[0], points[points.length - 1]);
    if (distance > maxDistance) {
      maxDistance = distance;
      index = i;
    }
  }
  if (maxDistance <= eps) return [points[0], points[points.length - 1]];
  return [
    ...simplifyRing(points.slice(0, index + 1), eps).slice(0, -1),
    ...simplifyRing(points.slice(index), eps),
  ];
};

/** A polygon ring must stay closed and keep at least 4 positions, otherwise PostGIS rejects it. */
const simplifyClosedRing = (ring, eps) => {
  let simplified = simplifyRing(ring, eps);
  if (simplified.length < 4) return null;
  const [first] = simplified;
  const last = simplified[simplified.length - 1];
  if (first[0] !== last[0] || first[1] !== last[1]) simplified = [...simplified, first];
  return simplified.length >= 4 ? simplified : null;
};

const simplifyGeometry = (geometry, eps) => {
  const polygons = geometry.type === 'Polygon' ? [geometry.coordinates] : geometry.coordinates;
  const simplified = polygons
    .map((rings) => rings.map((ring) => simplifyClosedRing(ring, eps)).filter(Boolean))
    .filter((rings) => rings.length > 0);
  return { type: 'MultiPolygon', coordinates: simplified };
};

const round = (value) => Math.round(value * 1e5) / 1e5; // ~1 m, plenty for a region filter

const features = readdirSync(rawDir)
  .filter((file) => file.endsWith('.json'))
  .sort()
  .map((file) => {
    const { code, name, geojson } = JSON.parse(readFileSync(join(rawDir, file), 'utf8'));
    const geometry = simplifyGeometry(geojson, tolerance);
    geometry.coordinates = geometry.coordinates.map((rings) =>
      rings.map((ring) => ring.map(([x, y]) => [round(x), round(y)])),
    );
    const points = geometry.coordinates.flat(2).length;
    console.log(`${code} ${name}: ${points} points`);
    return { type: 'Feature', properties: { code, name }, geometry };
  });

writeFileSync(
  out,
  JSON.stringify(
    {
      type: 'FeatureCollection',
      // ODbL requires attribution wherever the data is used (docs/08)
      attribution: '© OpenStreetMap contributors, ODbL. Simplified from admin_level=4 boundaries.',
      generated: new Date().toISOString().slice(0, 10),
      toleranceDegrees: tolerance,
      features,
    },
    null,
    1,
  ) + '\n',
);
console.log(`\n${features.length} regions -> ${out}`);

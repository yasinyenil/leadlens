# Campaign scenarios — renewable energy and warehousing in NRW, Hessen and Baden-Württemberg, and renewables in all of Germany

Seven ready-to-run campaign definitions: one renewables and one warehousing/logistics campaign per Bundesland,
plus a cross-theme one. They are data, not code — nothing here changes the application. The machine-readable
version is [`scripts/campaign-scenarios.json`](../scripts/campaign-scenarios.json), the loader is
[`scripts/seed-campaign-scenarios.mjs`](../scripts/seed-campaign-scenarios.mjs). A second file covers
[all of Germany for renewables](#all-of-germany-renewables-as-23-radius-regions--4-themes), 92 campaigns by centre
and radius.

```bash
node scripts/seed-campaign-scenarios.mjs --dry-run
```

```bash
node scripts/seed-campaign-scenarios.mjs --password 'your-admin-password' --variants
```

The loader goes through the REST API (`POST /api/v1/campaigns`, then `PUT …/keywords` and `PUT …/taxonomy`), not
through SQL, because the app resolves `campaign.region_polygon` from `regions-de.geojson` on create — a raw INSERT
would leave it null and the region component of every score would be 0. Campaigns are created **PAUSED** unless you
pass `--activate`, so no cron fires before you have looked at the keyword list. Scoring weights are not in the API
yet; the loader prints the `update campaign set scoring_weights = …` statements at the end. Every campaign is
created with its types (S3-24), e.g. `Logistik` + `Hessen`, so the campaigns page can be filtered by them.

## Four mechanics that shaped these scenarios

1. **For an `ADMIN_AREA` campaign, Overpass only ever sees the OSM tags, never the search terms.** A name regex over
   a whole Bundesland is refused by the public instance (`OverpassQueryBuilder`, S3-19), so the terms are left to
   Jobsuche, Wikidata and the website crawl. Consequence: a Bundesland-wide campaign needs *sparse, specific* tags.
   `industrial=*`, `office=*` and `plant:source=*` qualify; `building=warehouse` statewide does not — it matches tens
   of thousands of buildings. The area tags appear only in the RADIUS variants, where the name filter applies too.
2. **Only the first 10 approved search terms are used per run**, ordered alphabetically by term
   (`CampaignKeywordRepository.findApproved` + `maxTerms: 10` in Jobsuche, Wikidata and Places). So every scenario has
   exactly 10 approved SEED/EXPANDED terms; further ideas are stored with `approved = false` as a backlog you can swap
   in. An 11th approved term would be dropped without a word.
3. **Every OSM tag is one Overpass query**, and we hold four slots at most. Six to eight tags per campaign, and the
   crons are staggered (01:00, 02:00, 02:30, 03:00, 03:30, variants on fixed weekdays) so two Bundesland-wide runs
   never queue behind each other.
4. **NEGATIVE terms work on both sides**: Overpass gets `["name"!~"…",i]` on every statement, and Jobsuche drops a
   posting whose title, occupation or employer matches. `Solarium`/`Sonnenstudio` keep tanning salons out of a solar
   campaign; `Lagerverkauf`/`Selfstorage`/`Lagerraum` keep storage-rental and outlet names out of a warehouse one;
   `Zeitarbeit`/`Personaldienstleistung` suppress staffing agencies, which would otherwise dominate the job signal.

Every `OSM_TAG` below exists in `backend/src/main/resources/osm-tag-catalog.json` — tags outside it are dropped with a
warning at query build time. Sources are OSM, Jobsuche (Bundesagentur für Arbeit API), the company's own website
(robots.txt-respecting crawl) and Wikidata (CC0); no source on the "do not" list of `CLAUDE.md` is involved.

## The seven scenarios

| Key | Campaign | Region | Cron | Angle |
|---|---|---|---|---|
| `nw-logistik` | Kontraktlogistik & Fulfillment NRW | DE-NW | `0 2 * * *` | Rhine-Ruhr corridor, Duisburg port, Westphalian e-commerce hubs |
| `nw-erneuerbare` | Erneuerbare-Betreiber & Versorger NRW | DE-NW | `0 3 * * *` | Wind corridor Soest/Paderborn/Hochsauerland, PV on brownfields, Stadtwerke |
| `he-logistik` | Luftfracht & Pharmalogistik Rhein-Main | DE-HE | `30 2 * * *` | Frankfurt air cargo, bonded warehouses, GDP pharma, A5/A3 distribution |
| `he-erneuerbare` | Wind-Repowering & Wärmenetze Hessen | DE-HE | `30 3 * * *` | Nordhessen and Vogelsberg wind at repowering age, village heat networks |
| `bw-logistik` | Automotive- & Ersatzteillogistik BW | DE-BW | `0 1 * * *` | JIT/JIS supply around Stuttgart, spare-parts warehouses, Rhine ports |
| `bw-erneuerbare` | PV, Wasserkraft & Contracting BW | DE-BW | `0 2 * * 1,3,5` | Commercial rooftop PV, the many small hydro plants, contracting |
| `dach-pv-kombi` | Dach-PV-Potenzial auf Logistikhallen | RADIUS Duisburg 70 km | `0 6 * * 6` | Both themes at once: hall roofs as a PV, storage and truck-charging target |

### `nw-logistik` — Kontraktlogistik & Fulfillment NRW

NRW is the densest warehousing market in Germany, and the three sub-markets look different enough that the taxonomy
should separate them: contract logistics along the Rhine-Ruhr axis, port and terminal handling in Duisburg, and
e-commerce fulfilment in Westphalia (Hamm, Bielefeld, Paderborn). The scoring profile leans on hiring, because for a
warehouse operator a run of `Fachkraft für Lagerlogistik` and `Staplerfahrer` postings is the clearest public sign of
a new or growing site: `jobPostings 30`, `categoryFit 30`, `expansion 15`, `region 10`, `size 10`, `reachability 5`.

- Tags: `industrial=logistics`, `industrial=warehouse`, `industrial=distributor`, `industrial=depot`,
  `industrial=port`, `office=logistics`, `amenity=post_depot` (`shop=wholesale` held back, it is noisy).
- Terms: Logistik, Lagerlogistik, Spedition, Fulfillment, Kontraktlogistik, Distributionszentrum, plus the job-ad side
  Kommissionierer, Lagerleiter, Staplerfahrer, Disponent Spedition.
- Categories: `3pl`, `ecom`, `kep`, `hafen`, `kuehl`, `werkslager`.
- Radius variant: *Lagerflächen Rhein-Ruhr*, 60 km around Duisburg, adds `building=warehouse` and
  `building=industrial` — in a radius the name filter reaches Overpass, so the area tags stay targeted.

This is deliberately narrower than the demo campaign in `scripts/demo-data.sql` ("Warehouse NRW"); run both and you
can compare a broad and a focused keyword set on the same region.

### `nw-erneuerbare` — Erneuerbare-Betreiber & Versorger NRW

Split on purpose into the **operator/utility side** (statewide) and the **installer side** (radius only). Statewide
`craft=electrician` and `craft=roofer` would return several thousand small businesses and a crawl queue to match,
which is a lot of politeness budget for low-value leads. `plant:source=*` entries carry the extra `["operator"]`
filter in the query builder, so each park is found through the company behind it. Profile:
`categoryFit 35`, `jobPostings 20`, `expansion 15`, `region 15`, `size 10`, `reachability 5`.

- Tags: `plant:source=wind|solar|biogas|biomass`, `office=energy_supplier`, `office=engineer`.
- Terms: Photovoltaik, Solarpark, Windpark, Windenergie, Biogas, Energiepark, Bürgerenergie, Projektentwicklung Wind,
  Batteriespeicher, Netzanschluss. Backlog: Repowering, Direktvermarktung Strom.
- Categories: `wind-betreiber`, `pv-freiflaeche`, `projektierer`, `buergerenergie`, `bioenergie`, `versorger`,
  `speicher`.
- Radius variant: *PV- und Wärmehandwerk Ruhrgebiet*, 45 km around Dortmund, with the four craft tags.

### `he-logistik` — Luftfracht & Pharmalogistik Rhein-Main

What makes Hessen different from NRW is the air freight hub and the pharma industry around it: bonded warehouses,
known-consignor status, GDP-compliant temperature-controlled storage. That is why `luftfracht` and `pharma` are their
own categories and `Zolllager`, `Luftfrachtabfertigung` and `Zolldeklarant` are in the term list — a Zolldeklarant
posting is a strong tell for a customs-capable forwarder. Same hiring-weighted profile as `nw-logistik`.

- Tags: `industrial=logistics|warehouse|distributor|depot`, `office=logistics`, `amenity=post_depot`.
- Categories: `luftfracht`, `pharma`, `3pl`, `ecom`, `kep`, `werkslager`.
- Extra negative: `Reisebuero` — travel agencies otherwise surface on "Air Cargo"-style terms.
- Radius variant: *Frachtdrehkreuz Frankfurt*, 40 km, plus the building tags.

### `he-erneuerbare` — Wind-Repowering & Wärmenetze Hessen

Hessen's renewables story is older installations and heat, not new greenfield capacity: wind in Nordhessen and the
Vogelsberg reaching repowering age, energy cooperatives, and biogas-fed village heat networks in the Schwalm-Eder
area. `wind-repowering` and `betriebsfuehrung` are the two categories that pay for themselves here; the operator of an
ageing park and the company doing technical management are different buyers.

- Tags: `plant:source=wind|solar|biogas|biomass|hydro`, `office=energy_supplier`, `office=engineer`.
- Terms: Windpark, Repowering, Photovoltaik, Freiflächenanlage, Biogas, Nahwärme, Energiegenossenschaft, Wärmenetz,
  Anlagenbetrieb Wind, Betriebsführung Windenergie.
- Categories: `wind-repowering`, `betriebsfuehrung`, `buergerenergie`, `pv-freiflaeche`, `waerme`, `planung`,
  `versorger`.
- Radius variant: *Energietechnik Nordhessen*, 60 km around Kassel, adds `craft=metal_construction` and
  `office=research` — the supplier and institute side of the Kassel energy-technology cluster.

### `bw-logistik` — Automotive- & Ersatzteillogistik Baden-Württemberg

In BW, logistics is mostly a function of industry: JIT/JIS supply around the Stuttgart and Neckar plants, spare-parts
warehouses with huge SKU counts, dangerous-goods and bonded storage, and the Rhine ports of Karlsruhe and Mannheim.
The one category that is not a logistics provider is `intralogistik` — BW is full of companies building racking,
conveyors, shuttles and AGVs. Keep it if you want the partner/supplier side, drop it if you only want operators.

- Tags: `industrial=logistics|warehouse|distributor|depot|port`, `office=logistics`.
- Terms: Logistik, Spedition, Kontraktlogistik, Ersatzteillogistik, Intralogistik, Gefahrgutlager, Lagerlogistik,
  Kommissionierer, Behältermanagement, Just-in-Sequence.
- Categories: `automotive-jit`, `ersatzteil`, `3pl`, `intralogistik`, `gefahrgut`, `werkslager`.
- Radius variant: *Lagerflächen Region Stuttgart*, 50 km, plus `building=warehouse|industrial` and
  `industrial=factory`.
- Cron at 01:00 so it does not collide with the NRW runs.

### `bw-erneuerbare` — PV, Wasserkraft & Contracting Baden-Württemberg

Two things are specific to BW. First, hydro: hundreds of small run-of-river plants on the Rhine, Neckar, Danube and in
the Black Forest, which is why `plant:source=hydro` and the `wasserkraft` category are in the statewide set and not
only in a variant. Second, the Mittelstand angle — commercial rooftop PV with a self-consumption case, energy
contracting and efficiency services, and Agri-PV, which has a research base in the state. Runs Mon/Wed/Fri rather
than nightly: operator data moves slowly and the term list is the same every night.

- Tags: `plant:source=solar|hydro|wind|biogas`, `office=energy_supplier`, `office=engineer`.
- Terms: Photovoltaik, Solarpark, Wasserkraft, Windpark, Energiecontracting, Energieeffizienz, Bürgerenergie,
  Batteriespeicher, Wärmepumpe, Agri-Photovoltaik.
- Categories: `pv-gewerbedach`, `pv-freiflaeche`, `wasserkraft`, `wind`, `contracting`, `buergerenergie`, `versorger`.
- Radius variant: *Solarhandwerk Oberrhein*, 50 km around Freiburg, with `craft=electrician|roofer|hvac`.

### `dach-pv-kombi` — Dach-PV-Potenzial auf Logistikhallen

The scenario where the two themes meet: a logistics hall is a few thousand square metres of flat, unshaded,
load-bearing roof next to a yard full of trucks that will need charging. Target group is the hall's *decision maker*,
so the taxonomy sorts by who can say yes — owner-occupier, tenant, portfolio holder — rather than by logistics
service. It is a RADIUS campaign (70 km around Duisburg) precisely so `building=warehouse` is allowed and the name
filter still reaches Overpass; clone it with another centre point for Rhein-Main and Stuttgart. Weights shift to size
and fit: `categoryFit 35`, `size 20`, `region 15`, `expansion 15`, `jobPostings 10`, `reachability 5` — a hiring spree
says little about a roof.

- Categories: `eigentuemer-nutzer`, `mieter`, `bestandshalter`, `pv-vorhanden`, `flotte-laden`.
- `amenity=charging_station` is included unapproved: approve it if you want existing charging sites as a separate
  entry point.

## All of Germany: renewables as 23 radius regions × 4 themes

[`scripts/campaign-scenarios-erneuerbare-de.json`](../scripts/campaign-scenarios-erneuerbare-de.json) is a matrix, not
a list: the loader makes one campaign per theme and region, **92 campaigns**
named like "Windenergie · Raum Kassel". Every region is a **centre and a radius in km** (`RADIUS`), never a
Bundesland code.

```bash
node scripts/seed-campaign-scenarios.mjs --file campaign-scenarios-erneuerbare-de.json --dry-run
```

```bash
node scripts/seed-campaign-scenarios.mjs --file campaign-scenarios-erneuerbare-de.json --themes wind --regions kassel,hof --password 'your-admin-password'
```

`--themes` and `--regions` take keys from the tables below; without them everything is created. Start with one theme
or a few regions: 92 campaigns are 92 keyword lists to look at.

**Why a matrix.** A run uses the first 10 approved terms (mechanic 2), and "every kind of renewables company" does
not fit into 10 terms. So the subject is split into four themes with 10 terms each, and each theme runs in every
region. The size of a company is not a filter anywhere: the `size` weight is 5 in all four profiles, so a
three-person Solarteur is not scored down against a utility.

**Types (S3-24).** Every campaign gets `Erneuerbare Energien`, its theme, and the Bundesländer its circle lies in. The
campaigns page then narrows 92 rows to the 5 that are `Windenergie` + `Bayern`. A Land is listed for a circle when it
is the centre's own, makes up at least 15 % of the circle's German area, or lies in it by more than half (which is
how Bremen, Hamburg, Berlin and the Saarland get a campaign without a circle of their own).

### The regions

23 circles cover 98.2 % of Germany's area, measured on a 5 km grid against `regions-de.geojson`. What is left
out are edges: Sylt and Fehmarn, the Wadden Sea part of the coastal Länder, Berchtesgaden, the Prignitz corner and
the area east of Guben. Neighbouring circles overlap, so a company near a border becomes a lead of two campaigns;
the organization itself is stored once.

| Key | Centre | Latitude, longitude | km | Länder (types) | In Germany |
|---|---|---|---|---|---|
| `rendsburg` | Rendsburg | 54.304, 9.664 | 100 | Schleswig-Holstein, Hamburg | 81 % |
| `hamburg` | Hamburg | 53.551, 9.994 | 100 | Niedersachsen, Schleswig-Holstein, Hamburg, Bremen | 99 % |
| `schwerin` | Schwerin | 53.629, 11.415 | 100 | Mecklenburg-Vorpommern, Schleswig-Holstein, Hamburg | 98 % |
| `greifswald` | Greifswald | 54.096, 13.382 | 100 | Mecklenburg-Vorpommern | 73 % |
| `oldenburg` | Oldenburg | 53.141, 8.214 | 100 | Niedersachsen, Bremen | 93 % |
| `hannover` | Hannover | 52.375, 9.732 | 100 | Niedersachsen, Nordrhein-Westfalen | 100 % |
| `magdeburg` | Magdeburg | 52.131, 11.64 | 100 | Sachsen-Anhalt, Niedersachsen, Brandenburg | 100 % |
| `berlin` | Berlin | 52.52, 13.405 | 100 | Brandenburg, Berlin | 92 % |
| `leipzig` | Leipzig | 51.34, 12.375 | 100 | Sachsen, Sachsen-Anhalt, Thüringen | 100 % |
| `dresden` | Dresden | 51.051, 13.738 | 100 | Sachsen, Brandenburg | 69 % |
| `erfurt` | Erfurt | 50.978, 11.029 | 100 | Thüringen, Sachsen-Anhalt | 100 % |
| `kassel` | Kassel | 51.313, 9.481 | 100 | Hessen, Nordrhein-Westfalen, Niedersachsen, Thüringen | 100 % |
| `muenster` | Münster | 51.962, 7.626 | 100 | Nordrhein-Westfalen, Niedersachsen | 89 % |
| `koeln` | Köln | 50.938, 6.96 | 100 | Nordrhein-Westfalen, Rheinland-Pfalz | 84 % |
| `frankfurt` | Frankfurt am Main | 50.111, 8.682 | 100 | Hessen, Rheinland-Pfalz | 100 % |
| `idar-oberstein` | Idar-Oberstein | 49.711, 7.307 | 100 | Rheinland-Pfalz, Saarland | 78 % |
| `stuttgart` | Stuttgart | 48.776, 9.183 | 100 | Baden-Württemberg | 98 % |
| `freiburg` | Freiburg im Breisgau | 47.999, 7.842 | 75 | Baden-Württemberg | 52 % |
| `ravensburg` | Ravensburg | 47.782, 9.612 | 100 | Baden-Württemberg, Bayern | 65 % |
| `muenchen` | München | 48.137, 11.576 | 100 | Bayern | 87 % |
| `nuernberg` | Nürnberg | 49.452, 11.077 | 100 | Bayern | 100 % |
| `straubing` | Straubing | 48.881, 12.574 | 100 | Bayern | 77 % |
| `hof` | Hof | 50.313, 11.913 | 100 | Bayern, Thüringen, Sachsen | 83 % |

"In Germany" is the share of the circle that is German territory. The rest is sea or a neighbouring country, and
OpenStreetMap and Wikidata answer for it too: expect Dutch, French, Swiss, Austrian, Czech and Polish companies in
the border circles. Jobsuche does not, it only knows German postings.

**Why 100 km.** Smaller circles would be better for the name search (below) but 75 km needs 39 circles for the same
coverage, 156 campaigns. 100 km is also the largest size at which a circle still reads as one region.

### Mechanic 5: the name search is not dependable at this size

In a `RADIUS` campaign Overpass is also asked for each primary key with a name filter built from the search terms
(mechanic 1). That statement was measured against overpass-api.de on 2026-10-05, in the evening, with all four slots
free: 10 km answered in 3 s, 30 km in 15 s, 50 km was refused, and at 75 km one attempt of six answered (15 s) while
five were refused within 10 s with "the server is probably too busy" — the answer S3-19 saw for whole Bundesländer.
At 100 km, count on the tag statements (they are specific and answer at Bundesland size) and on Jobsuche, Wikidata
and the crawl for the terms; treat a name hit from OSM as a bonus, and a run that ends PARTIAL because of the name
statements as normal. Two ways to get the name search back where it matters: clone a campaign with a 25–30 km radius
around a cluster (Husum, Bremerhaven, Prenzlau, Freiburg …), or approve the held-back craft tags below in that clone.

### The themes

**`wind` — Windenergie** (Monday night)
- Tags: `plant:source=wind`, `office=energy_supplier`, `office=engineer`; held back, not approved: `craft=metal_construction`, `industrial=factory`, `industrial=port`
- Terms: Windenergie, Windkraft, Windpark, Windkraftanlagen, Repowering, Rotorblatt, Offshore-Wind, Servicetechniker Windenergieanlagen, Betriebsführung Windenergie, Projektentwicklung Wind. Backlog: Bürgerwindpark, Windgutachten, Turmbau, Direktvermarktung Strom
- Excluded: Zeitarbeit, Personaldienstleistung, Arbeitnehmerüberlassung
- Categories: `hersteller`, `projektierer`, `betreiber`, `buergerwind`, `service`, `betriebsfuehrung`, `gutachter`, `offshore`
- Weights: categoryFit 40, jobPostings 20, expansion 15, region 10, reachability 10, size 5

**`solar` — Solar & Speicher** (Tuesday night)
- Tags: `plant:source=solar`, `office=energy_supplier`, `office=engineer`; held back, not approved: `craft=electrician`, `craft=roofer`
- Terms: Photovoltaik, Solartechnik, Solaranlagen, Solarpark, Batteriespeicher, Energiespeicher, Solarteur, Monteur Photovoltaik, Agri-Photovoltaik, Freiflächenanlage. Backlog: Solarthermie, Mieterstrom, Wallbox, Balkonkraftwerk
- Excluded: Solarium, Sonnenstudio, Sonnenbank, Zeitarbeit, Personaldienstleistung, Arbeitnehmerüberlassung
- Categories: `installateur`, `pv-gewerbedach`, `pv-freiflaeche`, `hersteller`, `speicher`, `grosshandel`, `betrieb`, `buergerenergie`
- Weights: categoryFit 40, jobPostings 25, expansion 10, region 10, reachability 10, size 5

**`effizienz` — Energieeffizienz & Wärme** (Wednesday night)
- Tags: `craft=insulation`, `office=energy_supplier`, `office=engineer`; held back, not approved: `craft=hvac`, `craft=heating_engineer`, `craft=window_construction`
- Terms: Energieberatung, Energieeffizienz, Wärmepumpe, Energiecontracting, Gebäudesanierung, Energiemanagement, Gebäudeautomation, Kraft-Wärme-Kopplung, Fernwärme, Energieaudit. Backlog: Blockheizkraftwerk, Wärmedämmung, Abwärmenutzung, Smart Meter, Kommunale Wärmeplanung
- Excluded: Stromvergleich, Zeitarbeit, Personaldienstleistung, Arbeitnehmerüberlassung
- Categories: `energieberatung`, `contracting`, `waermepumpe`, `sanierung`, `automation`, `kwk`, `waermenetz`, `industrie`, `messdienst`
- Weights: categoryFit 40, jobPostings 20, expansion 15, region 10, reachability 10, size 5

**`zukunft` — Wasserstoff, Bioenergie & Netze** (Thursday night)
- Tags: `plant:source=biogas`, `plant:source=biomass`, `plant:source=hydro`, `office=energy_supplier`, `office=research`; held back, not approved: `amenity=charging_station`, `office=engineer`
- Terms: Wasserstoff, Elektrolyse, Brennstoffzelle, Biogas, Biomethan, Geothermie, Wasserkraft, Power-to-Gas, Ladeinfrastruktur, Virtuelles Kraftwerk. Backlog: Tiefengeothermie, Holzpellets, Sektorenkopplung, Smart Grid, Netzanschluss
- Excluded: Wasserstoffperoxid, Zeitarbeit, Personaldienstleistung, Arbeitnehmerüberlassung
- Categories: `wasserstoff`, `brennstoffzelle`, `biogas`, `biomasse`, `geothermie`, `wasserkraft`, `ptx`, `ladeinfrastruktur`, `netz`, `forschung`
- Weights: categoryFit 45, jobPostings 15, expansion 15, region 10, reachability 10, size 5

The held-back tags are the broad ones — every electrician, every heating installer, every factory in a 100 km
circle. Approve them in a small-radius clone, not here.

### Schedule

Weekly, PAUSED until you activate them. The weekday is the theme's, the time is the region's position in the table:
the first region at 20:00, the next every 25 minutes, the last at 05:10 the following morning. So at most one of
these campaigns starts at a time. They do run through the night, Monday evening to Friday morning, which is also
when the seven scenarios above have their slots (01:00–03:30): if you activate both sets, move one of them.

## After loading

1. Open each campaign in the wizard and read the keyword list — the LLM expansion (`keywords:expand`) will suggest
   more, and these lists are a starting point, not a verdict.
2. Run one campaign manually (`POST /api/v1/campaigns/{id}/runs`) and check the run outcomes per source before you
   activate the schedule. A Bundesland-wide first run is the expensive one.
3. Apply the `scoring_weights` statements the loader printed, then let the nightly rescoring (02:40) pick them up, or
   trigger a run to rescore immediately.
4. Only then set the campaign ACTIVE.

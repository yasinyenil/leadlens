-- Fictional demo data for screenshots and demos (S3-12). Every company, address, domain and person below is made up;
-- coordinates are near real NRW town centres so the map looks plausible. Load into an empty development database:
--   psql -h localhost -U leadlens leadlens -v ON_ERROR_STOP=1 -f scripts/demo-data.sql
-- Never load it into a database with real data: it adds a campaign and 24 organizations.
set search_path = leadlens, public;

begin;

insert into campaign (id, name, description, region_type, region_code, sources, schedule_cron, created_at)
values ('01a00000-0000-7000-8000-000000000001', 'Warehouse NRW',
        'Logistics and warehousing companies in North Rhine-Westphalia', 'ADMIN_AREA', 'DE-NW',
        array['OSM', 'JOBSUCHE', 'WEBSITE'], '0 2 * * *', now() - interval '32 days');

insert into campaign_keyword (id, campaign_id, kind, term, approved)
select gen_random_uuid(), '01a00000-0000-7000-8000-000000000001', kind, term, true
from (values ('SEED', 'Lager'), ('SEED', 'Logistik'), ('EXPANDED', 'Spedition'), ('EXPANDED', 'Fulfillment'),
             ('OSM_TAG', 'building=warehouse'), ('OSM_TAG', 'industrial=logistics')) as k(kind, term);

insert into taxonomy_category (id, campaign_id, code, label, description) values
  ('01a00000-0000-7000-8000-0000000000c1', '01a00000-0000-7000-8000-000000000001', '3pl', '3PL',
   'Contract logistics for other companies'),
  ('01a00000-0000-7000-8000-0000000000c2', '01a00000-0000-7000-8000-000000000001', 'ecom', 'E-commerce fulfilment',
   'Pick, pack and ship for online shops'),
  ('01a00000-0000-7000-8000-0000000000c3', '01a00000-0000-7000-8000-000000000001', 'cold', 'Cold storage',
   'Temperature-controlled warehousing'),
  ('01a00000-0000-7000-8000-0000000000c4', '01a00000-0000-7000-8000-000000000001', 'own', 'Manufacturer own warehouse',
   'A producer storing its own goods');

create temporary table demo (
  n int, name text, legal text, domain text, city text, postal text, street text, lat float8, lon float8,
  category text, employees text, score int, status text, postings int, days_ago int
) on commit drop;

insert into demo values
  (1,  'Rheinlager Logistik',        'GmbH',           'rheinlager-logistik.example', 'Krefeld',      '47809', 'Hafenstraße 12',     51.3388, 6.5853, 'c1', '250-999', 88, 'QUALIFIED',    4,  3),
  (2,  'Kühlhaus Köln-Niehl',        'GmbH & Co. KG',  'kuehlhaus-niehl.example',     'Köln',         '50735', 'Niehler Damm 40',    50.9913, 6.9607, 'c3', '50-249',  81, 'CONTACTED',    3,  5),
  (3,  'Ruhrpott Fulfillment',       'GmbH',           'ruhrpott-fulfillment.example','Dortmund',     '44147', 'Speicherstraße 7',   51.5286, 7.4516, 'c2', '50-249',  79, 'NEW',          3,  2),
  (4,  'Niederrhein Spedition Hoff', 'KG',             'spedition-hoff.example',      'Duisburg',     '47119', 'Am Parallelhafen 3', 51.4480, 6.7443, 'c1', '250-999', 76, 'WON',          2, 21),
  (5,  'Münsterland Frischelogistik','GmbH',           'ml-frische.example',          'Münster',      '48155', 'Hafenweg 22',        51.9480, 7.6384, 'c3', '50-249',  72, 'QUALIFIED',    2,  9),
  (6,  'Bergische Lagerhaus',        'GmbH',           'bergische-lagerhaus.example', 'Wuppertal',    '42285', 'Lagerstraße 1',      51.2621, 7.1860, 'c1', '10-49',   68, 'NEW',          2,  4),
  (7,  'Westfalen Versandzentrum',   'GmbH',           'wf-versand.example',          'Bielefeld',    '33609', 'Industriestraße 55', 52.0305, 8.5602, 'c2', '250-999', 66, 'NEW',          2,  1),
  (8,  'Rhein-Sieg Kontraktlogistik','GmbH',           'rs-kontrakt.example',         'Bonn',         '53117', 'Am Hafen 9',         50.7512, 7.0893, 'c1', '50-249',  63, 'CONTACTED',    1, 14),
  (9,  'Emscher Distribution',       'GmbH',           'emscher-distribution.example','Gelsenkirchen','45881', 'Logistikring 4',     51.5301, 7.0590, 'c1', '50-249',  61, 'NEW',          1,  6),
  (10, 'Sauerland Werkslager',       'GmbH',           'sauerland-werk.example',      'Arnsberg',     '59755', 'Werkstraße 18',      51.4290, 7.9927, 'c4', '250-999', 58, 'NEW',          1, 12),
  (11, 'Aachener Kühlkette',         'GmbH',           'kuehlkette-ac.example',       'Aachen',       '52068', 'Kühlweg 2',          50.7872, 6.1297, 'c3', '10-49',   56, 'QUALIFIED',    1, 17),
  (12, 'Paderborner Onlinelager',    'UG (haftungsbeschränkt)', 'pb-onlinelager.example', 'Paderborn', '33106', 'Fulfillmentweg 6', 51.7202, 8.7115, 'c2', '10-49', 54, 'NEW', 1, 7),
  (13, 'Lippe Logistikpark',         'GmbH',           'lippe-logistikpark.example',  'Hamm',         '59077', 'Zum Logistikpark 1', 51.6690, 7.8660, 'c1', '250-999', 51, 'NEW',          1, 24),
  (14, 'Düsseldorfer Stadtlager',    'GmbH',           'stadtlager-ddf.example',      'Düsseldorf',   '40221', 'Speditionstraße 11', 51.2139, 6.7516, 'c2', '10-49',   49, 'LOST',         0, 28),
  (15, 'Siegerland Stahl Lager',     'GmbH',           'sls-lager.example',           'Siegen',       '57072', 'Hüttenstraße 30',    50.8740, 8.0243, 'c4', '50-249',  46, 'NEW',          0, 11),
  (16, 'Oberhausen Cross-Dock',      'GmbH',           'ob-crossdock.example',        'Oberhausen',   '46049', 'Am Kanal 8',         51.4870, 6.8580, 'c1', '10-49',   44, 'NEW',          0, 15),
  (17, 'Bochumer Paketdienst',       'GmbH',           'bo-paket.example',            'Bochum',       '44793', 'Paketweg 3',         51.4780, 7.1960, 'c2', '50-249',  41, 'DISQUALIFIED', 0, 19),
  (18, 'Leverkusen Chemielager',     'GmbH',           'lev-chemielager.example',     'Leverkusen',   '51373', 'Rheinallee 50',      51.0300, 6.9830, 'c4', '50-249',  39, 'NEW',          0, 26),
  (19, 'Minden Weserlogistik',       'GmbH',           'weserlogistik.example',       'Minden',       '32423', 'Hafenstraße 2',      52.2960, 8.9150, 'c1', '10-49',   36, 'NEW',          0,  8),
  (20, 'Mönchengladbach Textillager','GmbH',           'mg-textillager.example',      'Mönchengladbach','41066','Nordpark 12',       51.2140, 6.4290, 'c4', '10-49',   33, 'NEW',          0, 13),
  (21, 'Soester Tiefkühlhaus',       'e.K.',           'soest-tk.example',            'Soest',        '59494', 'Kälteweg 5',         51.5720, 8.1060, 'c3', '1-9',     29, 'NEW',          0, 22),
  (22, 'Gütersloh Medienversand',    'GmbH',           'gt-medienversand.example',    'Gütersloh',    '33332', 'Versandstraße 9',    51.9050, 8.3850, 'c2', '250-999', 27, 'NEW',          0, 27),
  (23, 'Recklinghausen Umschlag',    'GmbH',           're-umschlag.example',         'Recklinghausen','45659','Umschlagplatz 1',    51.6050, 7.2150, 'c1', '10-49',   22, 'NEW',          0, 30),
  (24, 'Herforder Möbellager',       'GmbH',           'herford-moebel.example',      'Herford',      '32049', 'Möbelstraße 14',     52.1200, 8.6520, 'c4', '50-249',  18, 'NEW',          0, 16);

insert into organization (id, name, name_normalized, legal_form, domain, employee_range, description,
                          register_court, register_number, created_at)
select ('01a00000-0000-7000-8000-0000000001' || lpad(n::text, 2, '0'))::uuid, name || ' ' || legal, lower(name),
       legal, domain, employees,
       case category when 'c1' then 'Contract logistics, warehousing and distribution for industry and retail'
                     when 'c2' then 'Fulfilment for online shops: storage, picking, packing and returns'
                     when 'c3' then 'Temperature-controlled storage and distribution of food'
                     else 'Central warehouse of a manufacturer' end,
       'Amtsgericht ' || city, 'HRB ' || (10000 + n * 137), now() - (days_ago || ' days')::interval
from demo;

insert into location (id, organization_id, kind, street, postal_code, city, geom, geocode_source)
select gen_random_uuid(), ('01a00000-0000-7000-8000-0000000001' || lpad(n::text, 2, '0'))::uuid, 'HQ', street, postal,
       city, st_setsrid(st_makepoint(lon, lat), 4326)::geography, 'OSM'
from demo;

insert into contact_point (id, organization_id, type, value, is_generic)
select gen_random_uuid(), ('01a00000-0000-7000-8000-0000000001' || lpad(n::text, 2, '0'))::uuid, t, v, true
from demo, lateral (values ('WEBSITE', 'https://www.' || domain), ('EMAIL', 'info@' || domain),
                           ('PHONE', '+49' || (2000000000 + n * 7919)::text)) as c(t, v);

insert into organization_category (organization_id, category_id, confidence)
select ('01a00000-0000-7000-8000-0000000001' || lpad(n::text, 2, '0'))::uuid,
       ('01a00000-0000-7000-8000-0000000000' || category)::uuid, 0.9
from demo;

insert into signal (id, organization_id, type, title, occurred_at, external_id)
select gen_random_uuid(), ('01a00000-0000-7000-8000-0000000001' || lpad(n::text, 2, '0'))::uuid, 'JOB_POSTING',
       (array['Fachkraft für Lagerlogistik (m/w/d)', 'Staplerfahrer (m/w/d)', 'Kommissionierer (m/w/d)',
              'Teamleiter Lager (m/w/d)'])[p], now() - ((p * 4) || ' days')::interval, 'demo-' || n || '-' || p
from demo, generate_series(1, 4) as p
where p <= postings;

insert into lead (id, campaign_id, organization_id, score, score_breakdown, status, first_seen_at, last_scored_at)
select gen_random_uuid(), '01a00000-0000-7000-8000-000000000001',
       ('01a00000-0000-7000-8000-0000000001' || lpad(n::text, 2, '0'))::uuid, score,
       jsonb_build_array(
         jsonb_build_object('code', 'category', 'label', 'Category', 'points', least(30, score / 3), 'max', 30,
                            'reason', 'Fits a campaign category'),
         jsonb_build_object('code', 'job_postings', 'label', 'Job postings', 'points', least(25, postings * 7),
                            'max', 25, 'reason', postings || ' job postings in the last 30 days'),
         jsonb_build_object('code', 'size', 'label', 'Size', 'points', least(15, score / 6), 'max', 15,
                            'reason', employees || ' employees')),
       status, now() - (days_ago || ' days')::interval, now() - interval '1 hour'
from demo;

insert into lead_activity (id, lead_id, type, body, created_by, created_at)
select gen_random_uuid(), l.id, 'STATUS_CHANGE', 'NEW → ' || l.status, 'admin', now() - interval '2 days'
from lead l where l.campaign_id = '01a00000-0000-7000-8000-000000000001' and l.status <> 'NEW';

insert into campaign_run (id, campaign_id, status, triggered_by, started_at, finished_at, outcomes)
select gen_random_uuid(), '01a00000-0000-7000-8000-000000000001', 'SUCCEEDED', t,
       now() - (d || ' days')::interval, now() - (d || ' days')::interval + interval '14 minutes',
       jsonb_build_array(jsonb_build_object('source', 'OSM', 'status', 'SUCCEEDED', 'fetched', f, 'stored', s),
                         jsonb_build_object('source', 'JOBSUCHE', 'status', 'SUCCEEDED', 'fetched', f / 2,
                                            'stored', s / 3))
from (values (1, 'schedule', 412, 9), (2, 'schedule', 405, 14), (8, 'manual', 398, 211)) as r(d, t, f, s);

commit;

import {
  BriefcaseIcon,
  CircleHelpIcon,
  GlobeIcon,
  LandmarkIcon,
  MapIcon,
  UploadIcon,
} from 'lucide-react';
import type { Schemas } from '@/api/client';
import { t } from '@/i18n';
import { Tip } from './feedback';

type FieldProvenance = Schemas['FieldProvenance'];

function SourceIcon({ source }: { source: string | undefined }) {
  const props = { className: 'size-4', 'aria-hidden': true } as const;
  switch (source) {
    case 'WEBSITE':
      return <GlobeIcon {...props} />;
    case 'OSM':
      return <MapIcon {...props} />;
    case 'JOBSUCHE':
      return <BriefcaseIcon {...props} />;
    case 'CSV':
      return <UploadIcon {...props} />;
    case 'WIKIDATA':
      return <LandmarkIcon {...props} />;
    default:
      return <CircleHelpIcon {...props} />;
  }
}

export function provenanceText(source: FieldProvenance): string {
  const when = source.observedAt
    ? new Date(source.observedAt).toLocaleDateString()
    : t('unknown date');
  const how =
    source.method === 'SOURCE_FIELD'
      ? t('source field')
      : (source.method?.toLowerCase() ?? 'unknown');
  const quote = source.evidence ? `\n"${source.evidence}"` : '';
  return `${source.source ?? 'unknown'} · ${how} · ${when}${quote}`;
}

/**
 * The little source marker of docs/11: hover it and you learn where a field came from, when, and the line of the
 * page it was read from.
 *
 * It exists because this product asserts things about companies. "Where did you get my data?" is a question
 * docs/12 requires an answer to, and the answer belongs next to the value, not in a log file.
 */
export function ProvenanceIcon({ entry }: { entry: FieldProvenance | undefined }) {
  if (!entry) {
    return null;
  }
  const text = provenanceText(entry);
  return (
    <Tip text={text}>
      <span
        role="img"
        aria-label={text}
        tabIndex={0}
        className="ml-1.5 inline-block cursor-help align-middle opacity-55"
      >
        <SourceIcon source={entry.source} />
      </span>
    </Tip>
  );
}

import { Fragment } from 'react';

import { templateParts } from '@/shared/i18n/template';

import { LegalLink } from './LegalLink';

/** A sentence with `{terms}` and `{privacy}` slots, each filled with a link to that document. */
export function LegalSentence({ template }: { template: string }) {
  return (
    <>
      {templateParts(template).map((part, index) =>
        'text' in part ? (
          <Fragment key={index}>{part.text}</Fragment>
        ) : (
          <LegalLink key={index} type={part.slot === 'privacy' ? 'privacy' : 'terms'} />
        ),
      )}
    </>
  );
}

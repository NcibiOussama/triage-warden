import { HttpErrorResponse } from '@angular/common/http';

import { MessageKey } from '../i18n/en';

/** The codes the server returns for organisation actions; each has a text. */
const CODES = [
  'name_required',
  'name_invalid',
  'too_many_organisations',
  'not_member',
  'own_role',
  'owner_only',
  'last_owner',
  'member_not_found',
  'email_invalid',
  'already_member',
  'too_many_invitations',
  'invitation_not_found',
  'invitation_invalid',
  'invitation_other_email',
  'forbidden',
  'organisation_suspended',
  'organisation_not_found',
  'limit_invalid',
] as const;

type Code = (typeof CODES)[number];

/** The text for an error answer. An unknown code gets a general text, never the raw value. */
export function organisationError(error: unknown): MessageKey {
  const code: unknown = error instanceof HttpErrorResponse ? error.error?.code : undefined;
  if (typeof code === 'string' && (CODES as readonly string[]).includes(code)) {
    return `org.error.${code as Code}`;
  }
  return 'org.error.unknown';
}

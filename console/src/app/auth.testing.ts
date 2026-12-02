import { TestBed } from '@angular/core/testing';

import { AuthService, Role } from './auth';

/** For tests: a user signed in to "Acme" with the given role. */
export function signInAs(role: Role): void {
  const auth = TestBed.inject(AuthService);
  const organisation = { id: '00000000-0000-0000-0000-0000000000a1', name: 'Acme', role };
  auth.me.set({
    username: 'ada@example.test',
    name: 'Ada Lovelace',
    email: 'ada@example.test',
    organisation,
    organisations: [organisation],
  });
  auth.state.set('signed-in');
}

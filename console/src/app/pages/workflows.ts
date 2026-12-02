import { MessageKey } from '../i18n/en';

/** Who does a step. Each one has its own style in the diagram and in the legend. */
export type Owner = 'client' | 'platform' | 'agent' | 'outside' | 'sandbox' | 'human';

export interface Step {
  owner: Owner;
  title: MessageKey;
  detail: MessageKey;
  text: MessageKey;
}

/** A side path from one step: a refusal, or a loop back. */
export interface Branch {
  /** The step it leaves from, counted from 0. */
  from: number;
  kind: 'refused' | 'loop';
  title: MessageKey;
  detail: MessageKey;
}

export interface Workflow {
  id: string;
  status: 'available' | 'planned';
  title: MessageKey;
  intro: MessageKey;
  /** The one step drawn in amber: where the security of the workflow lies. */
  focal: number;
  steps: Step[];
  branches: Branch[];
}

/** Builds the four keys of step n of a workflow: wf.<id>.s<n>.{t,d,x}. */
function step(id: string, n: number, owner: Owner): Step {
  const base = `wf.${id}.s${n}`;
  return {
    owner,
    title: `${base}.t` as MessageKey,
    detail: `${base}.d` as MessageKey,
    text: `${base}.x` as MessageKey,
  };
}

function workflow(
  id: string,
  status: Workflow['status'],
  focal: number,
  owners: Owner[],
  branches: Omit<Branch, 'title' | 'detail'>[] = [],
): Workflow {
  return {
    id,
    status,
    title: `wf.${id}.title` as MessageKey,
    intro: `wf.${id}.intro` as MessageKey,
    focal,
    steps: owners.map((owner, index) => step(id, index + 1, owner)),
    branches: branches.map((branch, index) => ({
      ...branch,
      title: `wf.${id}.b${index + 1}.t` as MessageKey,
      detail: `wf.${id}.b${index + 1}.d` as MessageKey,
    })),
  };
}

/**
 * The main workflows of the platform, in the order a client meets them. The
 * number after the status is the focal step (from 0): checking untrusted
 * files, the sandbox, the model call, the key encryption, the tool gateway,
 * the human approval.
 * The texts are in the translation files; a missing key fails the build.
 */
export const WORKFLOWS: readonly Workflow[] = [
  workflow('import', 'available', 1, ['client', 'platform', 'platform', 'platform', 'platform']),
  workflow('git', 'planned', 2, ['client', 'platform', 'sandbox', 'platform', 'platform']),
  workflow('triage', 'available', 4, ['client', 'platform', 'agent', 'agent', 'outside', 'platform']),
  workflow('keys', 'available', 2, ['client', 'platform', 'platform', 'platform'], [
    { from: 1, kind: 'refused' },
  ]),
  workflow('investigate', 'planned', 2, ['agent', 'agent', 'platform', 'platform', 'agent', 'platform'], [
    { from: 2, kind: 'refused' },
    { from: 4, kind: 'loop' },
  ]),
  workflow('fix', 'planned', 4, ['platform', 'sandbox', 'sandbox', 'sandbox', 'human', 'platform'], [
    { from: 2, kind: 'loop' },
  ]),
];

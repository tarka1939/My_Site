import { ProposalStatus } from '../../core/api/model/proposalStatus';

/** What the inbox and the review page call each status. */
export const PROPOSAL_STATUS_LABELS: Readonly<Record<ProposalStatus, string>> = {
  PENDING: 'Waiting',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  SUPERSEDED: 'Replaced by a newer one',
};

import { DatePipe } from '@angular/common';
import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Observable, Subject, catchError, map, of, startWith, switchMap } from 'rxjs';
import { ProposalsService } from '../../../core/api/api/proposals.service';
import { ProposalPageResponse } from '../../../core/api/model/proposalPageResponse';
import { ApiProblem } from '../../../core/http/api-problem';
import { SKIP_ERROR_TOAST } from '../../../core/http/error.interceptor';
import { PROPOSAL_STATUS_LABELS } from '../../../shared/proposal-status/proposal-status';

const PAGE_SIZE = 20;

/** One source for the header cells and the stacked phone layout's labels, as on the other lists. */
const COLUMN = {
  change: 'Change',
  source: 'From',
  received: 'Received',
  status: 'Status',
  actions: 'Actions',
} as const;

type InboxState =
  | { readonly kind: 'loading' }
  | { readonly kind: 'loaded'; readonly response: ProposalPageResponse }
  /** 404: the inbox is turned off on the server, so the endpoint is not mapped. */
  | { readonly kind: 'off' }
  | { readonly kind: 'failed'; readonly message: string };

/**
 * The review inbox (#356): what is waiting for the admin, and on request what was already decided.
 * Every failure is rendered here, so the request sets SKIP_ERROR_TOAST.
 */
@Component({
  selector: 'app-admin-proposals-list',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, DatePipe],
  templateUrl: './admin-proposals-list.component.html',
  styleUrl: './admin-proposals-list.component.scss',
})
export class AdminProposalsListComponent {
  private readonly proposalsApi = inject(ProposalsService);

  protected readonly column = COLUMN;
  protected readonly statusLabels = PROPOSAL_STATUS_LABELS;
  protected readonly state = signal<InboxState>({ kind: 'loading' });
  protected readonly showDecided = signal(false);
  private page = 0;

  private readonly requested = new Subject<void>();

  constructor() {
    // switchMap, so ticking the box while a page loads replaces that request rather than racing it.
    this.requested
      .pipe(
        startWith(undefined),
        switchMap(() => this.load()),
        takeUntilDestroyed(),
      )
      .subscribe((state) => this.state.set(state));
  }

  protected toggleDecided(show: boolean): void {
    this.showDecided.set(show);
    this.goToPage(0);
  }

  protected goToPage(page: number): void {
    this.page = page;
    this.requested.next();
  }

  private load(): Observable<InboxState> {
    return this.proposalsApi
      .listProposals(
        {
          page: this.page,
          size: PAGE_SIZE,
          ...(!this.showDecided() && { status: 'PENDING' as const }),
        },
        'body',
        false,
        { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
      )
      .pipe(
        map((response): InboxState => ({ kind: 'loaded', response })),
        catchError((problem: ApiProblem | undefined) =>
          of<InboxState>(
            problem?.status === 404
              ? { kind: 'off' }
              : { kind: 'failed', message: problem?.detail ?? problem?.title ?? 'Try again later.' },
          ),
        ),
        startWith<InboxState>({ kind: 'loading' }),
      );
  }
}

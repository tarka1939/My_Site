import { DatePipe } from '@angular/common';
import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  EMPTY,
  Observable,
  Subject,
  catchError,
  distinctUntilChanged,
  finalize,
  map,
  merge,
  switchMap,
  tap,
} from 'rxjs';
import { ProposalsService } from '../../../core/api/api/proposals.service';
import { ProposalContent } from '../../../core/api/model/proposalContent';
import { ProposalDetail } from '../../../core/api/model/proposalDetail';
import { ProposedProject } from '../../../core/api/model/proposedProject';
import { ApiProblem } from '../../../core/http/api-problem';
import { SKIP_ERROR_TOAST } from '../../../core/http/error.interceptor';
import { NotificationService } from '../../../core/notifications/notification.service';
import { groupFieldErrors, joinMessages } from '../../../shared/form-errors/form-errors';
import { renderMarkdown } from '../../../shared/markdown/markdown';
import {
  PROJECT_FIELD_LABELS,
  projectFieldName,
} from '../../../shared/project-field-labels/project-field-labels';
import { PROPOSAL_STATUS_LABELS } from '../../../shared/proposal-status/proposal-status';
import { parseTags } from '../../../shared/tag-names/tag-names';

/** The text the admin can edit here before approving. `body` is the About page's. */
type EditableField = 'title' | 'description' | 'tags' | 'body';

/** A changed field shown as it is, not editable here: the project's own form can edit it after. */
interface ReadOnlyChange {
  readonly label: string;
  readonly now: readonly string[];
  readonly proposed: readonly string[];
}

const EDITABLE = ['title', 'description', 'tags'] as const;
const READ_ONLY = [
  'links',
  'images',
  'startedOn',
  'completedOn',
  'featured',
  'repoFullName',
] as const satisfies readonly (keyof ProposedProject)[];

/**
 * A field's value as lines of text. Links are written out rather than made clickable: the address
 * is what is being reviewed, and it has not been approved yet.
 */
function asLines(project: ProposedProject | null | undefined, field: keyof ProposedProject): string[] {
  const value = project?.[field];
  if (value === null || value === undefined) {
    return [];
  }
  if (typeof value === 'boolean') {
    return [value ? 'Yes' : 'No'];
  }
  if (typeof value === 'string') {
    return [value];
  }
  return value.map((item) => (typeof item === 'string' ? item : `${item.label}: ${item.url}`));
}

/** Tags are a set, so their order is not a change. */
function isSame(field: keyof ProposedProject, a: string[], b: string[]): boolean {
  const [x, y] = field === 'tags' ? [[...a].sort(), [...b].sort()] : [a, b];
  return x.length === y.length && x.every((line, index) => line === y[index]);
}

/**
 * One proposal beside what it would change (#356). The admin edits the text if they want to, then
 * approves or rejects it. Approving is what writes to the site.
 */
@Component({
  selector: 'app-admin-proposal-review',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, DatePipe],
  templateUrl: './admin-proposal-review.component.html',
  styleUrl: './admin-proposal-review.component.scss',
})
export class AdminProposalReviewComponent {
  private readonly proposalsApi = inject(ProposalsService);
  private readonly notifications = inject(NotificationService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  protected readonly labels = PROJECT_FIELD_LABELS;
  protected readonly statusLabels = PROPOSAL_STATUS_LABELS;

  protected readonly form = inject(FormBuilder).nonNullable.group({
    title: '',
    description: '',
    tags: '',
    body: '',
    // Never ticked for the admin: publishing is their choice, and a project may be private so far.
    publish: false,
  });

  protected readonly detail = signal<ProposalDetail | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal<string | null>(null);
  protected readonly deciding = signal(false);
  private readonly fieldErrors = signal<Record<string, string[]>>({});

  protected readonly pending = computed(() => this.detail()?.proposal.status === 'PENDING');
  protected readonly isNew = computed(
    () => this.detail()?.proposal.target === 'PROJECT' && this.detail()?.current === null,
  );

  /** The editable fields this proposal touches: every one for a new project, else what differs. */
  protected readonly editable = computed((): ReadonlySet<EditableField> => {
    const detail = this.detail();
    if (detail?.proposal.target === 'ABOUT') {
      return new Set(['body']);
    }
    return new Set(EDITABLE.filter((field) => this.isNew() || this.changes(detail, field)));
  });

  protected readonly readOnlyChanges = computed((): ReadOnlyChange[] => {
    const detail = this.detail();
    return READ_ONLY.filter((field) => this.changes(detail, field)).map((field) => ({
      label: PROJECT_FIELD_LABELS[field],
      now: asLines(detail?.current?.project, field),
      proposed: asLines(detail?.proposed.project, field),
    }));
  });

  /**
   * The repository name that approving would put in the public API, or null when there is none or it
   * is there already. The site never shows the name, and no form or endpoint can clear it.
   */
  protected readonly exposedRepository = computed((): string | null => {
    const detail = this.detail();
    if (!detail || !this.pending() || detail.stale) {
      return null;
    }
    if (this.changes(detail, 'repoFullName')) {
      return detail.proposed.project?.repoFullName ?? null;
    }
    return detail.published ? null : (detail.current?.project?.repoFullName ?? null);
  });

  protected readonly currentTags = computed(() =>
    asLines(this.detail()?.current?.project, 'tags').join(', '),
  );
  protected readonly currentDescription = computed(() =>
    renderMarkdown(this.detail()?.current?.project?.description ?? ''),
  );
  protected readonly currentBody = computed(() =>
    renderMarkdown(this.detail()?.current?.aboutBody ?? ''),
  );

  // The public pages' own rendering, bound through [innerHTML], which sanitizes. A proposal's text
  // is untrusted, so never bypassSecurityTrustHtml here. See shared/markdown/markdown.ts.
  private readonly descriptionValue = toSignal(this.form.controls.description.valueChanges, {
    initialValue: '',
  });
  private readonly bodyValue = toSignal(this.form.controls.body.valueChanges, { initialValue: '' });
  protected readonly descriptionPreview = computed(() => renderMarkdown(this.descriptionValue()));
  protected readonly bodyPreview = computed(() => renderMarkdown(this.bodyValue()));

  /** What the server refused that has no box on this page, such as a repository already in use. */
  protected readonly otherErrors = computed(() =>
    Object.entries(this.fieldErrors())
      .filter(([key]) => ![...this.editable()].some((field) => this.belongsTo(field, key)))
      .map(([key, messages]) => {
        const name = projectFieldName(key);
        const message = joinMessages(messages, 'Rejected by the server, which gave no reason.');
        return name ? `${name}: ${message}` : message;
      }),
  );

  private readonly reload = new Subject<string>();

  constructor() {
    merge(
      // paramMap rather than the snapshot, which would keep the first id if the router reused this.
      this.route.paramMap.pipe(
        map((params) => params.get('id') ?? ''),
        distinctUntilChanged(),
      ),
      this.reload,
    )
      .pipe(
        switchMap((id) => this.load(id)),
        takeUntilDestroyed(),
      )
      .subscribe();

    // A verdict describes the text that was sent, so an edit retires it.
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => this.fieldErrors.set({}));
  }

  protected errorFor(field: EditableField): string | null {
    const messages = Object.entries(this.fieldErrors())
      .filter(([key]) => this.belongsTo(field, key))
      .flatMap(([, list]) => list);
    return messages.length > 0
      ? joinMessages(messages, 'Rejected by the server, which gave no reason.')
      : null;
  }

  protected approve(): void {
    const detail = this.detail();
    if (!detail || detail.stale || !this.pending() || this.deciding()) {
      return;
    }
    this.decide(
      this.proposalsApi.approveProposal({
        id: detail.proposal.id,
        proposalApproval: {
          content: this.contentToApply(detail),
          publish: this.form.controls.publish.value,
        },
      }),
      detail.proposal.target === 'ABOUT' || detail.published || this.form.controls.publish.value
        ? 'Approved. The change is on the site.'
        : 'Approved. The project is still a draft.',
      detail.proposal.id,
    );
  }

  protected reject(): void {
    const detail = this.detail();
    if (!detail || !this.pending() || this.deciding()) {
      return;
    }
    this.decide(
      this.proposalsApi.rejectProposal({ id: detail.proposal.id }),
      'Rejected. Nothing on the site changed.',
      detail.proposal.id,
    );
  }

  /** What was proposed, with the boxes on this page in place of the fields they show. */
  private contentToApply(detail: ProposalDetail): ProposalContent {
    const { title, description, tags, body } = this.form.getRawValue();
    if (detail.proposal.target === 'ABOUT') {
      return { aboutBody: body };
    }
    const editable = this.editable();
    return {
      project: {
        ...detail.proposed.project,
        ...(editable.has('title') && { title }),
        ...(editable.has('description') && { description }),
        ...(editable.has('tags') && { tags: parseTags(tags) }),
      },
    };
  }

  private decide(request: Observable<unknown>, done: string, id: string): void {
    this.deciding.set(true);
    this.fieldErrors.set({});
    request.pipe(finalize(() => this.deciding.set(false))).subscribe({
      next: () => {
        this.notifications.info(done);
        this.router.navigateByUrl('/admin/proposals');
      },
      error: (problem: ApiProblem) => {
        const fieldErrors = problem?.fieldErrors ?? [];
        if (fieldErrors.length > 0) {
          this.fieldErrors.set(groupFieldErrors(fieldErrors));
        } else if (problem?.status === 409) {
          // Decided elsewhere, or the content changed since this page loaded. errorInterceptor has
          // said which; loading it again shows it.
          this.reload.next(id);
        }
      },
    });
  }

  private load(id: string): Observable<unknown> {
    this.loading.set(true);
    this.loadError.set(null);
    this.detail.set(null);
    return this.proposalsApi
      .getProposal({ id }, 'body', false, {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        tap((detail) => {
          const project = detail.proposed.project;
          this.form.setValue({
            title: project?.title ?? '',
            description: project?.description ?? '',
            tags: (project?.tags ?? []).join(', '),
            body: detail.proposed.aboutBody ?? '',
            publish: false,
          });
          this.detail.set(detail);
          this.loading.set(false);
        }),
        catchError((problem: ApiProblem | undefined) => {
          this.loadError.set(
            problem?.status === 404
              ? 'This proposal does not exist. Its project may have been deleted.'
              : 'Could not load this proposal. Nothing has been changed.',
          );
          this.loading.set(false);
          return EMPTY;
        }),
      );
  }

  /**
   * Whether the proposal has something to show for `field`. Once it is decided that is everything it
   * named, because after an approval the site already agrees with it.
   */
  private changes(detail: ProposalDetail | null, field: keyof ProposedProject): boolean {
    const proposed = detail?.proposed.project;
    if (!detail || proposed?.[field] === null || proposed?.[field] === undefined) {
      return false;
    }
    return (
      detail.proposal.status !== 'PENDING' ||
      detail.current === null ||
      !isSame(field, asLines(proposed, field), asLines(detail.current.project, field))
    );
  }

  /** `tags[2]` belongs to the one tags box. */
  private belongsTo(field: EditableField, key: string): boolean {
    return key === field || key.startsWith(`${field}[`);
  }
}

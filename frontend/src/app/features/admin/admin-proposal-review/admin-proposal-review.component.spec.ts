import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { ProposalsService } from '../../../core/api/api/proposals.service';
import { ProposalDetail } from '../../../core/api/model/proposalDetail';
import { ProposedProject } from '../../../core/api/model/proposedProject';
import { NotificationService } from '../../../core/notifications/notification.service';
import { clickOn, renderComponent, typeInto } from '../../../../testing/zoneless';
import { AdminProposalReviewComponent } from './admin-proposal-review.component';

const CURRENT: ProposedProject = {
  title: 'Equalizer',
  description: 'Old **text**',
  links: [{ label: 'Repo', url: 'https://example.com/r' }],
  images: [],
  tags: ['C++', 'DSP'],
  startedOn: '2025-01-01',
  completedOn: null,
  featured: false,
  repoFullName: 'tarka1939/Equalizer',
};

/** Every field the API sends is there, null where the proposal says nothing. */
const NOTHING: ProposedProject = {
  title: null,
  description: null,
  links: null,
  images: null,
  tags: null,
  startedOn: null,
  completedOn: null,
  featured: null,
  repoFullName: null,
};

function change(project: ProposedProject, overrides: Partial<ProposalDetail> = {}): ProposalDetail {
  return {
    proposal: {
      id: 'pr1',
      target: 'PROJECT',
      targetTitle: 'Equalizer',
      projectId: 'p1',
      status: 'PENDING',
      source: 'curator',
      reason: 'Version 2 added presets',
      createdAt: '2026-12-22T10:00:00Z',
      decidedAt: null,
    },
    proposed: { project: { ...NOTHING, ...project }, aboutBody: null },
    current: { project: CURRENT, aboutBody: null },
    published: true,
    stale: false,
    ...overrides,
  };
}

describe('AdminProposalReviewComponent', () => {
  type Fixture = ComponentFixture<AdminProposalReviewComponent>;

  let getProposal: ReturnType<typeof vi.fn>;
  let approveProposal: ReturnType<typeof vi.fn>;
  let rejectProposal: ReturnType<typeof vi.fn>;
  let info: ReturnType<typeof vi.fn>;
  let navigate: ReturnType<typeof vi.spyOn>;

  const host = (fixture: Fixture) => fixture.nativeElement as HTMLElement;
  const text = (fixture: Fixture) => host(fixture).textContent ?? '';
  const boxes = (fixture: Fixture) =>
    [...host(fixture).querySelectorAll('input, textarea')].map((element) => element.id);
  const approve = (fixture: Fixture) => clickOn(fixture, 'button[type="submit"]');
  const sent = () => approveProposal.mock.calls[0][0].proposalApproval;

  async function render(detail: ProposalDetail): Promise<Fixture> {
    getProposal.mockReturnValue(of(detail));
    return renderComponent(AdminProposalReviewComponent);
  }

  beforeEach(() => {
    getProposal = vi.fn();
    approveProposal = vi.fn().mockReturnValue(of({}));
    rejectProposal = vi.fn().mockReturnValue(of({}));
    info = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: ProposalsService, useValue: { getProposal, approveProposal, rejectProposal } },
        { provide: NotificationService, useValue: { info } },
        { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ id: 'pr1' })) } },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  });

  it('offers only what the proposal changes, each beside what the site says now', async () => {
    const fixture = await render(
      // The tags are the current ones in another order, which is no change.
      change({ title: 'Equalizer 2', tags: ['DSP', 'C++'], completedOn: '2026-12-01' }),
    );

    expect(boxes(fixture)).toEqual(['proposal-title']);
    expect(text(fixture)).toContain('Now: Equalizer');
    expect(text(fixture)).toContain('Completion date');
    expect(text(fixture)).toContain('2026-12-01');
    expect(text(fixture)).not.toContain('Start date');
  });

  it('sends the edited text with the rest of the proposal as it was', async () => {
    const fixture = await render(change({ title: 'Equalizer 2', completedOn: '2026-12-01' }));
    await typeInto(fixture, '#proposal-title', 'Equalizer II');
    await approve(fixture);

    expect(sent().content.project).toEqual({
      ...NOTHING,
      title: 'Equalizer II',
      completedOn: '2026-12-01',
    });
    expect(navigate).toHaveBeenCalledWith('/admin/proposals');
    expect(info).toHaveBeenCalledWith('Approved. The change is on the site.');
  });

  it('shows every text field of a new project, and publishes it only when told to', async () => {
    const fixture = await render(
      change({ title: 'New', description: 'd', tags: ['Java'] }, { current: null, published: false }),
    );
    expect(boxes(fixture)).toEqual([
      'proposal-title',
      'proposal-description',
      'proposal-tags',
      'proposal-publish',
    ]);
    expect(host(fixture).querySelector<HTMLInputElement>('#proposal-publish')?.checked).toBe(false);

    await typeInto(fixture, '#proposal-tags', 'Java, , Spring ');
    await clickOn(fixture, '#proposal-publish');
    await approve(fixture);

    expect(sent().content.project.tags).toEqual(['Java', 'Spring']);
    expect(sent().publish).toBe(true);
    expect(info).toHaveBeenCalledWith('Approved. The change is on the site.');
  });

  it('keeps a draft a draft when the box is left alone', async () => {
    const fixture = await render(change({ title: 'New title' }, { published: false }));
    await approve(fixture);

    expect(sent().publish).toBe(false);
    expect(info).toHaveBeenCalledWith('Approved. The project is still a draft.');
  });

  it("names a draft's repository beside the publish box, though the proposal does not mention it", async () => {
    const fixture = await render(change({ title: 'New title' }, { published: false }));

    const warning = host(fixture).querySelector('#proposal-repository');
    expect(warning?.textContent).toContain('tarka1939/Equalizer');
    expect(
      host(fixture).querySelector('#proposal-publish')?.getAttribute('aria-describedby'),
    ).toContain('proposal-repository');
  });

  it('warns that a live project would show a repository it does not name yet, and only then', async () => {
    const current = { project: { ...CURRENT, repoFullName: null }, aboutBody: null };
    const linking = await render(change({ repoFullName: 'tarka1939/secret' }, { current }));
    expect(host(linking).querySelector('#proposal-repository')?.textContent).toContain(
      'tarka1939/secret',
    );

    const already = await render(change({ title: 'New title' }));
    expect(host(already).querySelector('#proposal-repository')).toBeNull();
  });

  it('previews an About page and sends it as the whole body', async () => {
    const detail = change({});
    const fixture = await render({
      ...detail,
      proposal: { ...detail.proposal, target: 'ABOUT', targetTitle: 'About page', projectId: null },
      proposed: { project: null, aboutBody: 'Hello **there**' },
      current: { project: null, aboutBody: 'Old' },
    });
    expect(host(fixture).querySelector('.markdown-preview strong')?.textContent).toBe('there');

    await approve(fixture);
    expect(sent().content).toEqual({ aboutBody: 'Hello **there**' });
  });

  it('renders no markup of the submitter\'s own, in a preview or in a link', async () => {
    const fixture = await render(
      change({
        description: '<img src=x onerror=alert(1)> [x](javascript:alert(1))',
        links: [{ label: '<b>Repo</b>', url: 'javascript:alert(1)' }],
      }),
    );
    expect(host(fixture).querySelector('.markdown-body img, dl b, dl a')).toBeNull();
    expect(host(fixture).querySelector('a[href^="javascript"]')).toBeNull();
  });

  it('does not offer to approve a stale proposal, and can still reject it', async () => {
    const fixture = await render(change({ title: 'Equalizer 2' }, { stale: true }));
    expect(host(fixture).querySelector('button[type="submit"]')).toBeNull();
    expect(host(fixture).querySelector('[role="alert"]')?.textContent).toContain('has been edited since');

    // Enter in a text box submits a form with no submit button too.
    host(fixture).querySelector('form')?.dispatchEvent(new Event('submit'));
    expect(approveProposal).not.toHaveBeenCalled();

    await clickOn(fixture, '.reject');
    expect(rejectProposal).toHaveBeenCalledWith({ id: 'pr1' });
    expect(navigate).toHaveBeenCalledWith('/admin/proposals');
  });

  it('shows a decided proposal read-only, with everything it named', async () => {
    const detail = change({ title: CURRENT.title });
    const fixture = await render({
      ...detail,
      proposal: { ...detail.proposal, status: 'APPROVED', decidedAt: '2026-12-22T12:00:00Z' },
    });
    expect(text(fixture)).toContain('Approved');
    expect(host(fixture).querySelector<HTMLInputElement>('#proposal-title')?.readOnly).toBe(true);
    expect(host(fixture).querySelectorAll('button')).toHaveLength(0);
  });

  it('puts a refusal on the box it is about, or in a list when there is none', async () => {
    approveProposal.mockReturnValue(
      throwError(() => ({
        status: 400,
        fieldErrors: [
          { field: 'tags[1]', message: 'too long' },
          { field: 'title', message: 'must not be blank' },
          { field: 'repoFullName', message: 'already tracked' },
        ],
      })),
    );
    const fixture = await render(change({ title: 'x', tags: ['a', 'b'] }));
    await approve(fixture);

    expect(host(fixture).querySelector('#proposal-tags-error')?.textContent).toContain('too long');
    expect(host(fixture).querySelector('#proposal-title-error')?.textContent).toContain('blank');
    expect(host(fixture).querySelector('.notice li')?.textContent).toBe(
      'GitHub repository: already tracked',
    );
    expect(navigate).not.toHaveBeenCalled();

    await typeInto(fixture, '#proposal-title', 'y');
    expect(host(fixture).querySelector('.field-error')).toBeNull();
  });

  it('loads the proposal again after a conflict, to show what changed', async () => {
    approveProposal.mockReturnValue(throwError(() => ({ status: 409, fieldErrors: [] })));
    const fixture = await render(change({ title: 'Equalizer 2' }));
    getProposal.mockReturnValue(of(change({ title: 'Equalizer 2' }, { stale: true })));
    await approve(fixture);

    expect(getProposal).toHaveBeenCalledTimes(2);
    expect(text(fixture)).toContain('has been edited since');
  });

  it('says so when the proposal is gone', async () => {
    getProposal.mockReturnValue(throwError(() => ({ status: 404, fieldErrors: [] })));
    expect(text(await renderComponent(AdminProposalReviewComponent))).toContain('does not exist');
  });
});

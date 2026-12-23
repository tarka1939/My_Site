import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { ProposalsService } from '../../../core/api/api/proposals.service';
import { Proposal } from '../../../core/api/model/proposal';
import { clickOn, renderComponent } from '../../../../testing/zoneless';
import { AdminProposalsListComponent } from './admin-proposals-list.component';

const PENDING: Proposal = {
  id: 'pr1',
  target: 'PROJECT',
  targetTitle: 'Equalizer',
  projectId: 'p1',
  status: 'PENDING',
  source: 'curator',
  reason: 'Version 2 added presets',
  createdAt: '2026-12-22T10:00:00Z',
  decidedAt: null,
};
const REJECTED: Proposal = {
  ...PENDING,
  id: 'pr2',
  target: 'ABOUT',
  targetTitle: 'About page',
  projectId: null,
  status: 'REJECTED',
  decidedAt: '2026-12-22T11:00:00Z',
};

describe('AdminProposalsListComponent', () => {
  let listProposals: ReturnType<typeof vi.fn>;

  const page = (content: Proposal[], totalPages = 1, number = 0) =>
    of({ content, page: number, size: 20, totalElements: content.length, totalPages });
  const text = (fixture: ComponentFixture<unknown>) =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';

  beforeEach(() => {
    listProposals = vi.fn().mockReturnValue(page([PENDING]));
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: ProposalsService, useValue: { listProposals } }],
    });
  });

  it('asks for what is waiting, and links each one to its review page', async () => {
    const fixture = await renderComponent(AdminProposalsListComponent);

    expect(listProposals.mock.calls[0][0]).toEqual({ page: 0, size: 20, status: 'PENDING' });
    const link = (fixture.nativeElement as HTMLElement).querySelector('td a');
    expect(link?.getAttribute('href')).toBe('/admin/proposals/pr1');
    expect(link?.getAttribute('aria-label')).toBe('Review the change to Equalizer');
    expect(text(fixture)).toContain('Version 2 added presets');
  });

  it('shows decided ones too when asked, from the first page', async () => {
    listProposals.mockReturnValue(page([PENDING], 2));
    const fixture = await renderComponent(AdminProposalsListComponent);
    await clickOn(fixture, '.pagination button:last-child');
    expect(listProposals.mock.lastCall?.[0].page).toBe(1);

    listProposals.mockReturnValue(page([PENDING, REJECTED]));
    await clickOn(fixture, '#show-decided');

    expect(listProposals.mock.lastCall?.[0]).toEqual({ page: 0, size: 20 });
    expect(text(fixture)).toContain('About page');
    expect(text(fixture)).toContain('Rejected');
  });

  it('says so when nothing is waiting', async () => {
    listProposals.mockReturnValue(page([]));
    expect(text(await renderComponent(AdminProposalsListComponent))).toContain('Nothing is waiting');
  });

  it('says how to turn the inbox on when the server has it off', async () => {
    listProposals.mockReturnValue(throwError(() => ({ status: 404, title: 'x', fieldErrors: [] })));
    const fixture = await renderComponent(AdminProposalsListComponent);
    expect(text(fixture)).toContain('PROPOSALS_ENABLED=true');
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).toBeNull();
  });

  it('shows any other failure', async () => {
    listProposals.mockReturnValue(
      throwError(() => ({ status: 500, title: 'Broken', fieldErrors: [] })),
    );
    expect(text(await renderComponent(AdminProposalsListComponent))).toContain(
      'Could not load the proposals. Broken',
    );
  });

  it('keeps every table role and column name in the markup, for the stacked phone layout', async () => {
    const host = (await renderComponent(AdminProposalsListComponent)).nativeElement as HTMLElement;
    const roles = (selector: string) =>
      [...host.querySelectorAll(selector)].map((element) => element.getAttribute('role'));

    expect(roles('table')).toEqual(['table']);
    expect(roles('thead, tbody')).toEqual(['rowgroup', 'rowgroup']);
    expect(roles('tr')).toEqual(['row', 'row']);
    expect(roles('th')).toEqual(Array(5).fill('columnheader'));
    expect(roles('td')).toEqual(Array(5).fill('cell'));

    const headers = [...host.querySelectorAll('th')].map((th) => th.textContent?.trim());
    expect(headers).toEqual(['Change', 'From', 'Received', 'Status', 'Actions']);
    const labels = [...host.querySelectorAll('td')].map((td) =>
      td.querySelector('.cell-label')?.getAttribute('data-label'),
    );
    expect(labels).toEqual([undefined, 'From', 'Received', 'Status', undefined]);
  });
});

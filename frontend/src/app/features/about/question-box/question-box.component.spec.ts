import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { NEVER, of, throwError } from 'rxjs';
import { renderComponent, submitForm, typeInto } from '../../../../testing/zoneless';
import { GuestHelperService } from '../../../core/api/api/guestHelper.service';
import { SKIP_ERROR_TOAST } from '../../../core/http/error.interceptor';
import { QuestionBoxComponent } from './question-box.component';

const PROJECT = { id: 'cb318702-c0b0-4d6e-a255-05fd6454f699', title: 'Tool' };

describe('QuestionBoxComponent', () => {
  let getGuestHelperStatus: ReturnType<typeof vi.fn>;
  let askGuestHelper: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    getGuestHelperStatus = vi.fn().mockReturnValue(of({ available: true }));
    askGuestHelper = vi.fn().mockReturnValue(of({ answer: 'It sorts.', projects: [PROJECT] }));
    TestBed.configureTestingModule({
      imports: [QuestionBoxComponent],
      providers: [
        provideRouter([]),
        { provide: GuestHelperService, useValue: { getGuestHelperStatus, askGuestHelper } },
      ],
    });
  });

  function host(fixture: ComponentFixture<QuestionBoxComponent>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  async function askQuestion(question = 'What does Tool do?'): Promise<ComponentFixture<QuestionBoxComponent>> {
    const fixture = await renderComponent(QuestionBoxComponent);
    await typeInto(fixture, 'textarea', question);
    await submitForm(fixture);
    return fixture;
  }

  it('shows nothing when no question can be taken, or when that is unknown', async () => {
    for (const answer of [of({ available: false }), throwError(() => new Error('404')), NEVER]) {
      getGuestHelperStatus.mockReturnValue(answer);
      const fixture = await renderComponent(QuestionBoxComponent);
      expect(host(fixture).textContent?.trim()).toBe('');
    }
  });

  it('says that an AI answers, and links to what happens to the question', async () => {
    const fixture = await renderComponent(QuestionBoxComponent);

    expect(host(fixture).textContent).toContain('An AI model');
    expect(host(fixture).querySelector('a')?.getAttribute('href')).toBe('/privacy');
    expect(host(fixture).querySelector('[role="status"]')?.textContent?.trim()).toBe('');
  });

  it('shows the answer with a link to each project it is about', async () => {
    const fixture = await askQuestion();

    expect(askGuestHelper.mock.calls[0][0]).toEqual({ guestQuestion: { question: 'What does Tool do?' } });
    const status = host(fixture).querySelector('[role="status"]')!;
    expect(status.textContent).toContain('Answer written by AI');
    expect(status.querySelector('.answer__text')?.textContent).toBe('It sorts.');
    expect(status.querySelector('a')?.getAttribute('href')).toBe(`/projects/${PROJECT.id}`);
  });

  it('shows markup in an answer as text', async () => {
    askGuestHelper.mockReturnValue(of({ answer: '<img src=x> **[a](https://evil.example)**', projects: [] }));
    const fixture = await askQuestion();

    const text = host(fixture).querySelector('.answer__text')!;
    expect(text.children.length).toBe(0);
    expect(text.textContent).toBe('<img src=x> **[a](https://evil.example)**');
  });

  it('sends nothing for a blank question, and says so', async () => {
    const fixture = await askQuestion('   ');

    expect(askGuestHelper).not.toHaveBeenCalled();
    expect(host(fixture).querySelector('[role="alert"]')?.textContent).toBe('Type a question first.');
    expect(host(fixture).querySelector('textarea')?.getAttribute('aria-invalid')).toBe('true');
  });

  it('asks once at a time, says it is working, and leaves the button focusable', async () => {
    askGuestHelper.mockReturnValue(NEVER);
    const fixture = await askQuestion();
    await submitForm(fixture);

    expect(askGuestHelper).toHaveBeenCalledTimes(1);
    const button = host(fixture).querySelector('button')!;
    expect(button.disabled).toBe(false);
    expect(button.getAttribute('aria-disabled')).toBe('true');
    expect(host(fixture).querySelector('[role="status"]')?.textContent).toContain('Writing an answer');
  });

  it("shows a limit's own words, and one plain sentence for every other failure", async () => {
    askGuestHelper.mockReturnValue(throwError(() => ({ status: 429, rateLimited: true, detail: 'Try tomorrow.' })));
    let fixture = await askQuestion();
    expect(host(fixture).querySelector('[role="alert"]')?.textContent).toBe('Try tomorrow.');

    askGuestHelper.mockReturnValue(throwError(() => ({ status: 500, rateLimited: false, detail: 'NPE at Foo' })));
    fixture = await askQuestion();
    expect(host(fixture).querySelector('[role="alert"]')?.textContent).toContain('No answer could be written');
  });

  it('keeps its failures out of the global toast', async () => {
    await askQuestion();

    expect(getGuestHelperStatus.mock.calls[0][2].context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(askGuestHelper.mock.calls[0][3].context.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});

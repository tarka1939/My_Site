import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { GuestHelperService } from '../../../core/api/api/guestHelper.service';
import { GuestAnswer } from '../../../core/api/model/guestAnswer';
import { ApiProblem } from '../../../core/http/api-problem';
import { SKIP_ERROR_TOAST } from '../../../core/http/error.interceptor';

const NO_ANSWER = 'No answer could be written just now. Please try again in a moment.';

/**
 * The question box (Phase 7g, #362): one question to an AI model, one answer from what the site
 * publishes. Renders nothing until the server says it can take a question, so while the feature is
 * off, or the day's questions are used up, a visitor sees no sign of it.
 *
 * The answer is a model's output shaped by what a stranger typed. It is bound as text and never
 * passed to the Markdown renderer, and the only links beside it are to projects the server matched.
 */
@Component({
  selector: 'app-question-box',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './question-box.component.html',
  styleUrl: './question-box.component.scss',
})
export class QuestionBoxComponent {
  private readonly api = inject(GuestHelperService);

  protected readonly form = new FormGroup({
    question: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(/\S/), Validators.maxLength(500)],
    }),
  });
  protected readonly available = signal(false);
  protected readonly asking = signal(false);
  protected readonly answer = signal<GuestAnswer | null>(null);
  protected readonly problem = signal<string | null>(null);
  /** Whether the problem is the question itself, and not the attempt to answer it. */
  protected readonly unusable = signal(false);

  constructor() {
    this.api
      .getGuestHelperStatus('body', false, { context: quiet() })
      .pipe(takeUntilDestroyed())
      .subscribe({
        next: (status) => this.available.set(status.available),
        // Left hidden. A box that cannot answer is worth less than none.
        error: () => undefined,
      });
  }

  protected ask(): void {
    if (this.asking()) {
      return;
    }
    this.answer.set(null);
    this.problem.set(null);
    this.unusable.set(this.form.invalid);
    if (this.form.invalid) {
      this.problem.set('Type a question first.');
      return;
    }

    this.asking.set(true);
    this.api
      .askGuestHelper({ guestQuestion: this.form.getRawValue() }, 'body', false, { context: quiet() })
      .subscribe({
        next: (answer) => {
          this.asking.set(false);
          this.answer.set(answer);
        },
        error: (problem: ApiProblem) => {
          this.asking.set(false);
          // A 429's detail is written for the visitor (docs/openapi.yaml). Nothing else's is.
          this.problem.set((problem?.rateLimited && problem.detail) || NO_ANSWER);
        },
      });
  }
}

/** This component says what went wrong beside the form, so the global toast stays out of it. */
function quiet(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}

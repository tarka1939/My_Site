import { Routes } from '@angular/router';
import { authGuard } from '../../core/auth/auth.guard';

/**
 * Every route here inherits `description` and `robots: NOINDEX` from the parent `admin` route in
 * `app.routes.ts` -- SeoTitleStrategy resolves route data by walking the activated chain, so the
 * subtree is covered by that one declaration.
 *
 * The two unauthenticated pages below say what they are, since they are the only ones a crawler or
 * a person can actually reach without a token. The guarded pages beneath keep the subtree's generic
 * description: they sit behind `authGuard`, so nothing that reads meta tags ever renders them, and
 * writing five descriptions no client will ever see is noise, not thoroughness.
 */
export const ADMIN_ROUTES: Routes = [
  {
    path: 'login',
    loadComponent: () => import('./admin-login/admin-login.component').then((m) => m.AdminLoginComponent),
    title: 'Krzysztof Tarka - Admin login',
    data: { description: 'Sign in to manage projects and messages on Krzysztof Tarka.' },
  },
  {
    path: 'forgot-password',
    loadComponent: () =>
      import('./forgot-password/forgot-password.component').then((m) => m.ForgotPasswordComponent),
    title: 'Krzysztof Tarka - Forgot password',
    data: { description: 'Request a password reset link for the Krzysztof Tarka admin account.' },
  },
  {
    path: '',
    // canActivateChild, not canActivate: moving between these pages reuses this componentless
    // parent, and a reused route's canActivate never runs again. As canActivate, an admin whose
    // session expired on /admin/projects could still open the About editor -- its load is a public
    // GET, so it filled -- and only met the login page on save, losing the edit (#151's review).
    // A child guard runs on every navigation into the subtree, the first one included.
    canActivateChild: [authGuard],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'projects' },
      {
        path: 'projects',
        loadComponent: () =>
          import('../admin/admin-projects-list/admin-projects-list.component').then(
            (m) => m.AdminProjectsListComponent,
          ),
        title: 'Krzysztof Tarka - Admin - Projects',
      },
      {
        path: 'projects/new',
        loadComponent: () =>
          import('../admin/admin-project-form/admin-project-form.component').then(
            (m) => m.AdminProjectFormComponent,
          ),
        title: 'Krzysztof Tarka - Admin - New project',
      },
      {
        path: 'projects/:id/edit',
        loadComponent: () =>
          import('../admin/admin-project-form/admin-project-form.component').then(
            (m) => m.AdminProjectFormComponent,
          ),
        title: 'Krzysztof Tarka - Admin - Edit project',
      },
      {
        path: 'about',
        loadComponent: () =>
          import('../admin/admin-about-form/admin-about-form.component').then(
            (m) => m.AdminAboutFormComponent,
          ),
        title: 'Krzysztof Tarka - Admin - About page',
      },
      {
        path: 'proposals',
        loadComponent: () =>
          import('../admin/admin-proposals-list/admin-proposals-list.component').then(
            (m) => m.AdminProposalsListComponent,
          ),
        title: 'Krzysztof Tarka - Admin - Proposals',
      },
      {
        path: 'proposals/:id',
        loadComponent: () =>
          import('../admin/admin-proposal-review/admin-proposal-review.component').then(
            (m) => m.AdminProposalReviewComponent,
          ),
        title: 'Krzysztof Tarka - Admin - Review proposal',
      },
      {
        path: 'messages',
        loadComponent: () =>
          import('../admin/admin-messages-list/admin-messages-list.component').then(
            (m) => m.AdminMessagesListComponent,
          ),
        title: 'Krzysztof Tarka - Admin - Messages',
      },
      {
        path: 'messages/:id',
        loadComponent: () =>
          import('../admin/admin-message-detail/admin-message-detail.component').then(
            (m) => m.AdminMessageDetailComponent,
          ),
        title: 'Krzysztof Tarka - Admin - Message',
      },
      {
        path: 'analytics',
        loadComponent: () =>
          import('../admin/admin-analytics/admin-analytics.component').then(
            (m) => m.AdminAnalyticsComponent,
          ),
        title: 'Krzysztof Tarka - Admin - Analytics',
      },
    ],
  },
];

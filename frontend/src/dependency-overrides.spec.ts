import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';

/**
 * package.json's `overrides` force a patched version of a package under the one dependency that
 * pulls it in, before that dependency asks for the patch itself (#244). An override outlives its
 * reason silently: npm goes on applying it after the parent has moved on, and the tree stays pinned
 * to a version nobody chose any more. So each override is listed here with the version that fixes
 * its advisory, and this file fails in the pull request that makes one unnecessary -- the one that
 * upgrades the parent -- saying to delete it.
 *
 * Read from package-lock.json rather than node_modules: the lockfile is committed, so this checks
 * what CI and Netlify install, and needs no install to run.
 */
const OVERRIDES: { parent: string; child: string; fixedIn: string; advisory: string }[] = [
  // The piscina override under @angular/build (GHSA-67c8-pqhq-4rmx) was removed in #267:
  // @angular/build 21.2.25 pins 5.3.2 itself, and the 'still needed' case below failed and said so.
  // The basic-ftp override under get-uri (GHSA-c475-qrg2-pj4r, fixed in 6.2.1) was removed in #344
  // the same way: get-uri 8.0.2 asks for ^6.2.4 itself.
];

/** Walk up from cwd to the frontend root, as `api-origin-hints.spec.ts` does; throw, never guess. */
function projectRoot(): string {
  let dir = process.cwd();
  for (;;) {
    for (const candidate of [dir, join(dir, 'frontend')]) {
      if (existsSync(join(candidate, 'angular.json')) && existsSync(join(candidate, 'package-lock.json'))) {
        return candidate;
      }
    }
    const parent = dirname(dir);
    if (parent === dir) {
      throw new Error('could not locate the frontend project root (angular.json + package-lock.json) from cwd ' + process.cwd());
    }
    dir = parent;
  }
}

const ROOT = projectRoot();

interface LockEntry {
  /** Present only when the package is installed under another name, as an npm alias. */
  name?: string;
  version?: string;
  dependencies?: Record<string, string>;
}

const manifest = JSON.parse(readFileSync(join(ROOT, 'package.json'), 'utf8')) as {
  overrides?: Record<string, Record<string, string>>;
};
const lock = JSON.parse(readFileSync(join(ROOT, 'package-lock.json'), 'utf8')) as {
  packages: Record<string, LockEntry>;
};

/**
 * Every installed copy of `name`, wherever npm nested it and whatever it is installed as. A key
 * names the folder, which is the package's name unless it is an alias (`"x": "npm:basic-ftp@5"`):
 * then the entry's own `name` says what it really is, and the folder name says nothing.
 */
function installed(name: string): LockEntry[] {
  const marker = 'node_modules/';
  return Object.entries(lock.packages)
    .filter(([path, entry]) => (entry.name ?? path.slice(path.lastIndexOf(marker) + marker.length)) === name)
    .map(([, entry]) => entry);
}

/** `[major, minor, patch]`, ignoring any prerelease tag. */
function parse(version: string): number[] {
  const match = /(\d+)\.(\d+)\.(\d+)/.exec(version);
  if (!match) {
    throw new Error(`not a full x.y.z version: ${version}`);
  }
  return match.slice(1, 4).map(Number);
}

function atLeast(version: string, floor: string): boolean {
  const [a, b] = [parse(version), parse(floor)];
  const i = a.findIndex((part, k) => part !== b[k]);
  return i === -1 || a[i] > b[i];
}

/**
 * The lowest version a dependency range admits, for the forms where that is the version written:
 * an exact pin (`5.2.0`, as `@angular/build` 21.2.24 pinned piscina), `=`, `^` (as `get-uri` asks for
 * basic-ftp), `~` and `>=`. Anything else throws rather than guessing: `>5.3.1` admits nothing
 * at 5.3.1, so reading its digits would keep an override its parent no longer needs, and `5.x`,
 * a hyphen range or a `||` union has no single version to read.
 */
function lowestAdmitted(range: string): string {
  const match = /^(?:\^|~|>=|=)?(\d+\.\d+\.\d+)$/.exec(range.trim());
  if (!match) {
    throw new Error(`cannot read the lowest version of the range ${range}; teach lowestAdmitted this form`);
  }
  return match[1];
}

describe('package.json overrides', () => {
  it('are exactly the ones listed here, so each has a stated reason to be removed', () => {
    const declared = Object.entries(manifest.overrides ?? {}).flatMap(([parent, children]) =>
      Object.keys(children).map((child) => `${child} under ${parent}`),
    );

    expect(declared.sort()).toEqual(OVERRIDES.map(({ parent, child }) => `${child} under ${parent}`).sort());
  });

  it.each(OVERRIDES)('leave no copy of $child older than $fixedIn ($advisory)', ({ child, fixedIn }) => {
    const versions = installed(child).map((entry) => entry.version ?? '(no version)');

    expect(versions.length, `${child} is not in package-lock.json at all`).toBeGreaterThan(0);
    expect(versions.filter((version) => !atLeast(version, fixedIn))).toEqual([]);
  });

  it.each(OVERRIDES)('$child under $parent is still needed', ({ parent, child, fixedIn }) => {
    const ranges = installed(parent).map((entry) => entry.dependencies?.[child]);

    // A parent that has left the tree, or stopped depending on the child, leaves the override
    // doing nothing at all -- which is also a reason to remove it.
    expect(ranges.length, `${parent} is no longer installed; remove its override`).toBeGreaterThan(0);
    for (const range of ranges) {
      expect(range, `${parent} no longer depends on ${child}; remove the override`).toBeDefined();
      expect(
        atLeast(lowestAdmitted(range as string), fixedIn),
        `${parent} now asks for ${child} ${range}, which already excludes every version before ` +
          `${fixedIn}. Remove the override from package.json and from OVERRIDES in this file.`,
      ).toBe(false);
    }
  });
});

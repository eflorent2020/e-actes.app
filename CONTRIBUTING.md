# Contributing: git flow

| Branch | From | Merges into | Lives |
|---|---|---|---|
| `main` | — | — | forever; production, every commit is a release or a hotfix |
| `develop` | `main` | — | forever; integration, the next release |
| `feature/<topic>` (`fix/`, `chore/` too) | `develop` | `develop` (PR) | until merged |
| `release/X.Y.Z` | `develop` | `main` (PR), then back to `develop` | while stabilizing the release |
| `hotfix/X.Y.Z` | `main` | `main` (PR), then back to `develop` | until merged |

`ci.yaml` rejects pull requests that break these rules (e.g. a `feature/*` to `main`).

**Branch protection** (GitHub, on `main` and `develop`, admins included): no direct push, no force push, no
deletion; a pull request with every `CI` job green (`Git flow branch rules`, `Backend tests`, `Frontend tests and
build`, `Workflow lint`, `Image build and smoke test`) and resolved conversations. No approval required (solo
maintainer: GitHub does not let you approve your own PR). `main` also requires the branch to be up to date.
Only **merge commits** are allowed: a squash or rebase would rewrite the release commits, and `main` and
`develop` would stop sharing history (every back-merge would conflict). Merged branches are deleted
automatically. Tags (`vX.Y.Z`) are not protected and are pushed directly.

## Feature

```bash
git switch develop && git pull
git switch -c feature/contact-form
# ... commits ...
git push -u origin feature/contact-form
gh pr create --base develop
```

After the merge, `build.yaml` publishes `:develop` images.

## Release

```bash
git switch develop && git pull
git switch -c release/1.2.0
# bump versions if needed (backend/pom.xml, frontend/package.json), last fixes only
git push -u origin release/1.2.0
gh pr create --base main --title "Release 1.2.0"
# once merged:
git switch main && git pull
git tag -a v1.2.0 -m "1.2.0" && git push origin v1.2.0      # -> :1.2.0, :1.2, :latest
gh pr create --base develop --head main --title "Back-merge 1.2.0"   # develop is protected: back-merge by PR
```

Then deploy (DEPLOY.md): `ssh root@poney.pianoml.org 'EACTES_IMAGE_TAG=1.2.0 bash -s' < deploy/install.sh`.

## Hotfix

```bash
git switch main && git pull
git switch -c hotfix/1.2.1
# ... fix ...
gh pr create --base main
# once merged: tag v1.2.1 on main, then the back-merge PR main -> develop (as for a release)
```

## Rules of thumb

- Database migrations only move forward: a rollback across a migration needs a database backup.
- Tests: see AGENT.md (cccc cognitive complexity > 5, or a regex).
- With the `git-flow` CLI (`git flow init -d`), the same names apply: `feature/`, `release/`, `hotfix/`,
  version tag prefix `v`.

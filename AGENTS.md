# Agent notes for this fork

This is `tomekfab/BYDMate`, a personal fork of `AndyShaman/BYDMate`. Builds go to one car
through the private update channel on the Mac mini (`tools/private-updates/`).

## Releases go from `main` only

Never publish an APK built from a feature branch, not even "just for a car test". Merge the
PR into `main` first, then build from `origin/main`.

Before you build a release:

1. **Build from `origin/main`.** Run `git fetch origin` and check out a clean tree at
   `origin/main`. Check: `git merge-base --is-ancestor HEAD origin/main` succeeds and
   `git status --short` is empty.
2. **Check three version numbers and pick a higher one.** The new `versionCode` in
   `app/build.gradle.kts` must be higher than every one of these:
   - `origin/main`: `git show origin/main:app/build.gradle.kts | grep versionCode`
   - what the mini serves: decode the `payload` of
     `https://bobs-mac-mini-openclaw.tail3549c7.ts.net:9444/manifest.json` (URL-safe Base64 JSON)
     and read `versionCode`. The current release is also in
     `~/Library/Application Support/BYDMateUpdates/releases/manifest.json` on the mini.
   - what the car has installed (ask the user, or read it from remote diagnostics).

   If `origin/main` is behind what the mini serves, a release was made from a branch. Stop
   and get that branch merged into `main` before you build anything new.
3. **Bump the version on `main`** through a PR, with a `CHANGELOG.md` entry, and merge it.
4. **Build, stage and publish on the Mac mini** as described in `tools/private-updates/README.md` ("Release from main"). Both signing keys are on the mini since 6.9.

## Pull requests

- `origin` is the fork, `upstream` is `AndyShaman/BYDMate`. Open every PR on the fork:
  `gh pr create --repo tomekfab/BYDMate --base main`.
- The T3 `pull_request_create` tool has twice opened PRs on upstream by mistake
  (AndyShaman/BYDMate#530 and #534). Do not use it in this repo.

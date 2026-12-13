# BYDMate private update channel

The channel serves one signed manifest and immutable APKs. It uses Node 22 or
later and has no package dependencies. The server listens on
`127.0.0.1:8788` and accepts `GET` and `HEAD` for `/manifest.json` and
`/apk/<sha256>.apk`. It accepts the loopback authority and the configured
tailnet HTTPS authority `bobs-mac-mini-openclaw.tail3549c7.ts.net:9444`.
The APK path and the manifest use the same external origin.

## Release from main

Releases are built only from `origin/main`. The full rule and the version checks are in
the repo's `AGENTS.md`. In short: merge first, check the `versionCode` on `origin/main`, on
the mini's served manifest and on the car, and release a higher one.

Since 6.9 (2026-12-13) releases are built on the Mac mini. The user moved both signing
keys there so a release no longer waits for the MacBook. The keys on the mini:

- APK signing key: the MacBook's debug keystore, SHA-256
  `645969d3ed31c6f2d38e7530acc4fdc7ae60f456b97bb85b8280c85e8805a9b1`. A copy is at
  `~/.config/bydmate/signing/debug.keystore`, and it is also installed as
  `~/.android/debug.keystore`, so Gradle signs debug builds with it. The mini's own old
  keystore is kept as `~/.android/debug.keystore.mini-original`.
- Manifest signing key: `~/.config/bydmate/private-updates/manifest-signer.pem`.

Both files are mode 600 in mode-700 folders. Never print them or copy them anywhere else.
The car only accepts an APK signed with the key above; an APK with another key cannot
update the installed app.

Steps, all on the mini:

1. **Clean checkout of `origin/main`**, for example a detached worktree. Build env:
   `JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home`,
   `ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`, `node` in `~/.local/bin`.
2. **Build:**
   `./gradlew :app:assembleDebug -PbydmateUpdateChannel=bydmate-mini -PbydmateUpdatePublicKey="$(openssl pkey -in ~/.config/bydmate/private-updates/manifest-signer.pem -pubout -outform DER | base64)"`.
   Check the signer with `apksigner verify --print-certs`; it must be the SHA-256 above.
3. **Stage:** `node tools/private-updates/publish.mjs stage` with `--apk`, `--build-tools`
   (an SDK build-tools folder), `--staged-dir` (a new folder under `~/.config/bydmate/`),
   `--private-key` (the manifest key), `--installed-version` (the version the car runs),
   `--apk-signer-sha256` (the signer above), `--expires-at-ms` (at most 14 days ahead) and
   `--notes` (a path to a text file, not the text itself).
4. **Apply:** `node tools/private-updates/publish.mjs apply` with `--staged-dir`,
   `--release-dir "$HOME/Library/Application Support/BYDMateUpdates/releases"` and
   `--public-key "$HOME/Library/Application Support/BYDMateUpdates/channel/production-public.der"`.
5. **Verify** over `https://bobs-mac-mini-openclaw.tail3549c7.ts.net:9444/manifest.json`:
   the payload is URL-safe Base64 JSON. Check `versionCode`, and that the APK at `apkPath`
   downloads with the same SHA-256. Then delete the staged folder.

## Mac mini service

Use service ID `bydmate-private-updates` for Mac mini change reservations.
The `com.bydmate.private-updates` user LaunchAgent runs the server under
`~/Library/Application Support/BYDMateUpdates/channel`. Releases live in
the sibling `releases` directory. The LaunchAgent sandbox denies writes to
the channel and release directories. The publisher runs outside that sandbox
when a reservation is active.

After a change, fetch `/manifest.json` over the tailnet HTTPS route and
compare it and the digest-addressed APK with the signed release on the
MacBook. Tailscale Serve forwards port 9444 to loopback port 8788.

Install a bootstrap APK once to enable this channel. Build it and later
releases with `-PbydmateUpdateChannel=bydmate-mini` and
`-PbydmateUpdatePublicKey=<Base64 DER SPKI>`. Keep the installed APK's signer
and raise the version code for each update. In BYDMate, use **Check for
updates** in Settings and confirm installation while parked.

## Stage off the Mini

Use Android SDK Build Tools and a candidate APK signed with the installed
BYDMate APK signer. First establish the version code and signer SHA-256
fingerprint from the installed build or the exact APK used to install it.
Run `aapt dump badging` and `apksigner verify --print-certs` on that APK.
Pass the reported fingerprint in lowercase with no separators. The
publisher independently inspects the candidate with the SDK, checks the
signer and version, and signs a manifest for the bytes it staged.

Use the operator's protected local P-256 manifest signing key in PEM format. Since 6.9
both keys live on the Mini; see "Release from main". The staged directory must be a new path under a
trusted local directory.

```sh
node tools/private-updates/publish.mjs stage \
  --apk "$CANDIDATE_APK" \
  --build-tools "$ANDROID_BUILD_TOOLS" \
  --staged-dir "$STAGED_DIR" \
  --private-key "$MANIFEST_PRIVATE_KEY_PEM" \
  --installed-version "$INSTALLED_VERSION_CODE" \
  --apk-signer-sha256 "$INSTALLED_APK_SIGNER_SHA256" \
  --expires-at-ms "$EXPIRES_AT_MS" \
  --notes "$RELEASE_NOTES_UTF8_FILE"
```

Use Unix milliseconds and an expiry within 14 days. Transfer the staged
`manifest.json` and `apk/<sha256>.apk` together. The receiver needs the
trusted DER SPKI public pin provisioned separately. Use the same public pin
in Android.

## Apply and serve

Use a trusted destination directory on a local filesystem that supports
exclusive hard links and atomic rename. Give the publisher write access to
the destination and the server account read access. Keep destination ancestors
and the staging tree under trusted operator control while applying. Keep the
staged input and the public pin outside the served release directory.

```sh
node tools/private-updates/publish.mjs apply \
  --staged-dir "$STAGED_DIR" \
  --release-dir "$RELEASE_DIR" \
  --public-key "$MANIFEST_PUBLIC_SPKI_DER"

node tools/private-updates/server.mjs "$RELEASE_DIR"
```

Use this same apply command for a local test or an authorized Mini apply.
Before configuring the Mini runner or HTTPS ingress, check the loopback port,
ACLs, existing routes and forwarded Host. The ingress must use an accepted
Host and the serving account must have read-only release access.

Every apply takes the same `.publish.lock` in the destination. Under that
lock it verifies the staged signature and expiry and re-reads the current
signed manifest. Even an expired current manifest sets the version floor.
Apply verifies the staged APK into a temporary file, syncs it, and links it
into its digest path. An existing digest path must contain identical bytes.
Apply syncs the APK and its directory before replacing the manifest with a
single rename. It retains prior APKs.

A retry reports `unchanged` when the current release already matches. To
refresh expiry, restage the same APK and notes with the original installed
baseline and a later expiry. Apply checks that every signed field except
expiry matches the current release. If an apply reports a lock, wait for the
owner to stop before retrying. After an interrupted apply, inspect
`.publish.lock/owner.json` for the host and PID and confirm the publisher has
stopped before removing the lock. If the owner file was never written, verify
through the runner and process list that no apply is active. After confirming
that, remove only the stale lock and any abandoned `.asset-*.tmp` and
`.manifest-*.tmp` scratch files, then retry. If a published build needs a
fix, issue a new manifest for a fixed APK with a higher version code.
Android rejects rollback.

## Verify locally

```sh
node --test tools/private-updates/test/channel.test.mjs
```

The suite reads Android's committed fixture. To produce a Node fixture for
Android, set `BYDMATE_WRITE_NODE_FIXTURE` to a fresh path outside the
checkout when running the Node suite. Then set `BYDMATE_UPDATE_TEST_FIXTURE`
to that same path when running the Android verifier tests. Both use test keys.

```sh
./gradlew :app:testDebugUnitTest --tests '*PrivateUpdateManifestTest' \
  --tests '*PrivateUpdateVerifierTest' --offline
```

## Archive from the old Mac mini (2026-12-04)

Plain-text copy of `~/Library/Application Support/BYDMateUpdates/channel/` from the old
Mac mini. It serves the signed `manifest.json` and APK files on `127.0.0.1:8788`
(`server.mjs`, run under `sandbox-exec` with `server.sb`). `publish.mjs` signs and
publishes a release.

- `source-ref.txt`: commit `c179c4df…` the files were built from. It is not on GitHub.
- `production-public.der.hex`: the update-signing public key (DER, hex). The binary
  `production-public.der` was not copied; rebuild it with `xxd -r -p`.
- Not archived: `releases/` (APK and manifest, copied as data in a later step) and `logs/`.
- Hard-coded ingress host in `server.mjs`: `bobs-mac-mini-openclaw.tail3549c7.ts.net:9444`.

Review the files before use. The old host was compromised from 2026-02 to 2026-11.

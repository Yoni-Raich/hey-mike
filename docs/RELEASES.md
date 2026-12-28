# Releases

Hey Mike releases are Developer Preview artifacts until production signing
and complete phone E2E are established.

## Choose the channel

Check [published releases](https://github.com/Yoni-Raich/hey-mike/releases)
and [dev preview](#manual-dev-preview) at release time. Compare package, version
code and signer with the intended upgrade device. A local version override
can differ from the values in the checkout.

## Manual dev preview

Use GitHub Actions → Publish dev APK → Run workflow on main. The
[workflow](../.github/workflows/dev-nightly.yml) checks out dev. Check the
dev head and its CI results before starting. A push or timer cannot publish.
The existing dev-nightly tag and APK filename keep installed apps working.
Only this rolling test asset is replaced. An unchanged commit is skipped.

Use version.properties as the local build and minimum code. For example,
0.19.0-dev.1301 uses 1301. For beta use 0.19.0-beta.N with versionCode N.
The manual workflow picks the highest of this minimum, the previous preview
code plus one and the latest stable code plus one. It puts that number in
the APK code and name. Missing release metadata stops publication.
Before a stable release, choose a code above both channels and a plain
version such as 0.19.0. Update the shared file when changing stage or
preparing a local build that needs to upgrade a published preview.

Keep the existing test key in the repository secrets `DEV_KEYSTORE_BASE64`,
`DEV_KEYSTORE_PASSWORD`, `DEV_KEY_ALIAS` and `DEV_KEY_PASSWORD`. Never commit
key material or print it in logs.

## Versioned release

1. **Scope.** Review changes since the last published tag, including fixes,
   compatibility, migrations and known gaps. Pick a passing `dev` SHA.
   Exclude undecided experiments. Choose patch for fixes, minor for new
   compatible features and major for a breaking release. Call out breaking
   changes explicitly during 0.x development.
2. **Prepare.** Branch `release/X.Y.Z` from that SHA. Set both version fields
   using the rules above. Draft notes and an upgrade recovery plan. Limit
   this branch to release work. Review the diff against `main` in a PR.
3. **Validate.** Run the [validation recipe](#validation-recipe) on the
   candidate. With approval merge to `main`. Verify its CI and build the
   final files from the exact main commit in a clean checkout. Repeat the
   gate for a changed revision. Check the signed APK on a phone and verify
   the Windows files being shipped. Record SHA, hashes and test results.
   Stop on failure. A rebuilt file needs fresh package checks.
4. **Publish.** With publication approval, tag that exact commit `vX.Y.Z`.
   Attach the verified files and notes. Check the tag, downloaded hashes,
   package line and updater channel. A green tag build alone cannot prove
   which files users received.
5. **Close.** Bring version changes and release fixes back to `dev` through
   review. Check CI and [clean up](../CONTRIBUTING.md#close-or-hand-off).
   For a broken published version, warn users and prepare a new patch with
   a higher code. Preserve existing versioned files and tags.

## Historical example

The v0.13.0 developer preview used these values.

- package: `dev.androidagent.app.dev`;
- versionCode: `27`;
- APK: `hey-mike-0.13.0.apk`;
- SHA-256: `B965F9EC93A16873DB2E95B433006DD05BF9A9A7264C09ADB027A91D7C5BBDD7`;
- signing: APK Signature Scheme v3 with the local Android debug key.

This is test-only signing. It is installable for local testing, not a production
release. The public release page is
[v0.13.0 on GitHub](https://github.com/Yoni-Raich/hey-mike/releases/tag/v0.13.0).
v0.10.0 was the first release named Hey Mike.

Assets are named `hey-mike-X.Y.Z.apk` from v0.10.0; earlier releases used
`android-agent-X.Y.Z.apk`. v0.6.1 to v0.7.2 cannot control the phone: their
release APKs install without the code-mode helper. v0.7.3 is the first
published APK with device control.

## Check the release APK on a phone

A release APK is not debuggable, and Android treats it differently from the
debug builds used during development (for example, it extracts only `lib*.so`
native files). Before publishing, install the signed candidate itself on a
phone, confirm every staged `lib*.so` is in the app's `nativeLibraryDir`, and
run one short task that uses a device tool.

## Version rules

Before a release, update both `versionCode` and `versionName` in
`version.properties`. The tag, APK asset name, and embedded APK version must
match. Never replace a published asset with a different file.

The in-app updater uses separate channels. The `dev` package
(`dev.androidagent.app.dev`) reads the `dev-nightly` prerelease and requires a
higher versionCode. The `prod` package (`dev.androidagent.app`) reads the latest
normal release. Its release notes must contain a standalone
`Package: dev.androidagent.app` line; otherwise the updater refuses the asset.
The downloaded APK must also have that package, a higher versionCode, and the
installed app's signing certificate before the installer opens. Keep the
metadata, APK manifest, and actual signing certificate aligned.

For an update, choose a version code higher than all builds being upgraded
within the package, including previews. A first prod install beside dev starts
with separate data. Decide how to handle account and chat migration before
publishing.

Release candidates should be built from the validated `main` history. Keep
`dev` builds for integration and testing. A flavor named `prod` does not by
itself provide production signing or production readiness.

## Validation recipe

Run the full gate in [AGENTS.md](../AGENTS.md) and record the results for
the candidate commit. Compare the [CI jobs](../.github/workflows/android.yml)
with the checks you ran locally.

For Windows, build the distribution, run its packaged self-check and record
the exit code. When shipping the MSI, run `:desktop-app:releaseMsi`. Verify the
version and SHA-256 sidecar. State whether the installer is signed. A checksum
alone cannot confirm who made the package.

For a candidate APK, also verify its package and version with Android build
tools, check zip alignment, and verify APK Signature Scheme v3. Record the
exact artifact hash and every untested hardware or account path. A release
record must say clearly when a physical device was not tested.

## Signing and distribution

Treat any APK signed with a debug key as test-only. Verify the certificate
for each release and document its intended audience.
Production distribution needs a separately managed release key, a documented
key-protection process, a production package choice, and fresh phone E2E proof.
Do not commit keystores, credentials, pairing codes, or tokens.

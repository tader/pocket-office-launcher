# CI and release delivery

Every Pocket Office repository has GitHub Actions checks on pushes to every branch,
pull requests, and manual dispatch. The Android components share the reusable
workflow in this repository. Callers pin it and its helper scripts to one exact
commit; the launcher tests its own workflow changes directly. All external actions
are pinned to commit SHAs.

## Android checks and artifacts

Each component checks out its own requested revision, then fetches the exact sibling
revisions in `.github/components.json`. It runs its unit tests and builds its debug
AAR or APK. Native consumers also build the JNI bridge for arm64-v8a and x86_64.
The toolkit builds its example app. The core runs Rust tests; the launcher also
compiles device tests and runs the native/server integration tests. Device tests are
compiled, not executed on a physical device by this workflow.

CI uploads component artifacts and test reports. Release delivery rebuilds and tests
the released revision, then attaches release AARs/APKs, a dependency revision manifest,
and SHA-256 checksums to the GitHub release. The core also attaches its Rust source
crate. Feature applications remain library modules assembled by the launcher; their
AARs do not bundle their transitive sibling dependencies. Their source revisions are
recorded alongside the artifact.

Dependency locks intentionally do not float with sibling `main` branches. To update a
component, clone the launcher beside it and run, from their parent directory:

```sh
python3 pocket-office-launcher/.github/scripts/update-components.py pocket-office-agenda
```

Review and commit the changed `.github/components.json`; its next CI run checks the
new combination. To upgrade the shared workflow itself, change both its `uses:` SHA
and the matching `automation_ref` in the CI and release callers.

## Releases

Use Conventional Commit messages such as `feat: add a feature` and `fix: correct a bug`.
Release Please opens or updates a release PR on `main`, updating `VERSION`, the
changelog, and release tracking. The Rust manifests and lockfiles carry matching
version annotations; preserve those annotations when updating Cargo dependencies.
The workflow explicitly dispatches CI for bot-created release PRs because workflows
created with `GITHUB_TOKEN` do not automatically trigger another workflow.

Review and merge the release PR when ready. That creates a `vX.Y.Z` GitHub release
and starts delivery in the same workflow. No personal access token is required.
The repository setting allowing GitHub Actions to create pull requests must be
enabled. Release jobs are restricted to trusted pushes to `main`; fork PR checks
receive no signing secrets. Releases are not automatically merged.

## APK signing

Without signing secrets, release delivery attaches an explicitly named **unsigned**
launcher or standalone FreeCell APK for signing outside CI. CI debug APKs use a temporary debug identity and
are development artifacts; they are not a stable update channel.

For an installable release APK, set these four repository secrets on
`tader/pocket-office-launcher` (suite), `tader/pocket-office-chat` (standalone Chat) and
`tader/pocket-office-freecell` (standalone game). Chat release delivery requires them.

- `ANDROID_KEYSTORE_BASE64`: base64 encoding of the selected release keystore.
- `ANDROID_KEYSTORE_PASSWORD`: keystore password.
- `ANDROID_KEY_ALIAS`: signing key alias.
- `ANDROID_KEY_PASSWORD`: signing key password.

Use the existing signing identity if updates must preserve compatibility with an
already-installed APK. Configure all four secrets together. The release workflow
decodes the keystore into a temporary private file and removes it after the build;
credentials and the keystore are never release artifacts. Android version names
come from `VERSION`, and version codes use the release workflow's monotonic run
number. If a previously distributed app has a larger version code, increase the
`ANDROID_VERSION_CODE_OFFSET` repository variable before releasing an update.

### Publisher identity

All three APKs share one self-signed publisher key. The Chat broker requires Core
and Chat signatures to match, and the System App Store and in-app updates only
accept APKs signed like the installed app. A different key therefore needs an
uninstall and reinstall on every device (local data is lost).

The publisher is the maintainer's original Android debug key (`androiddebugkey`,
PKCS12, valid until 2056), kept because the installed APKs were signed with it.
Its store and key password is the well-known debug default, so the keystore file
itself is the only secret: never share it, and keep a backup.

- Certificate SHA-256:
  `1e72cab42b58f76797cd3420da12958744fc6ea54f3cbd4894c8ed072913eec4`
- Pinned in `pocket-office-chat` `.github/scripts/build-chat.py` (Chat releases fail
  on any other signer) and `pocket-office-system` `store/StoreCatalog.kt`. Changing
  the key means changing both pins and reinstalling every app.

The maintainer keeps a copy outside every repository, in a private folder
(`~/.pocket-office/signing/`, mode `700`), with a backup in a password manager:

| File | Secret |
| --- | --- |
| `keystore.base64` | `ANDROID_KEYSTORE_BASE64` |
| `password.txt` | `ANDROID_KEYSTORE_PASSWORD` and `ANDROID_KEY_PASSWORD` (identical for PKCS12) |
| `alias.txt` | `ANDROID_KEY_ALIAS` |

Never commit these files, paste them into issues or chat, or put them in URLs.

### Provisioning another repository

Only repositories that build a standalone APK need the secrets. Library-only
components (agenda, word, sheet, ...) never sign anything.

1. Make sure the repository's release workflow passes secrets to the reusable
   workflow (`secrets: inherit`) and that its Gradle app module reads
   `POCKET_SIGNING_STORE`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and
   `ANDROID_KEY_PASSWORD` (see `suite/build.gradle.kts`).
2. With `gh` signed in as an account with admin rights on the repository, set the
   secrets from the files, so the values never appear on screen or in shell history:

   ```sh
   D=~/.pocket-office/signing; R=tader/pocket-office-<repo>
   gh secret set ANDROID_KEYSTORE_BASE64 -R $R < $D/keystore.base64
   gh secret set ANDROID_KEYSTORE_PASSWORD -R $R < $D/password.txt
   gh secret set ANDROID_KEY_PASSWORD -R $R < $D/password.txt
   gh secret set ANDROID_KEY_ALIAS -R $R < $D/alias.txt
   gh secret list -R $R
   ```

3. Check the signature of the next release APK against the certificate above:

   ```sh
   apksigner verify --print-certs <downloaded>.apk | grep SHA-256
   ```

4. If the System App Store should offer the new APK, add it to the store catalog
   (`pocket-office-system`, `store/StoreCatalog.kt`).

## Server images

The server checks Rust tests, isolated HTTP contracts, dataset restore, calendar and
messaging fixtures, Python bridge tests, and Node adapter tests. Tests use synthetic
credentials, temporary databases and local mocks. One optional Hermes source-adapter
check runs only when `POCKET_HERMES_SOURCE` is provided.

Main-branch delivery builds and smoke-tests native Linux amd64 and arm64 images.
Only after both pass are their digests combined into GHCR multi-platform tags:

- `ghcr.io/tader/pocket-office-server:edge` and `:sha-<commit>` for validated main builds.
- `:<version>` and `:latest` for stable releases; prereleases receive only their version tag.

`server/compose.release.example.yaml` shows how to consume a released image with a
persistent data volume. Set your own environment values; never commit them. GHCR may
initially create a private package even for a public repository: review package
visibility after its first publication if anonymous image pulls are required.

This setup delivers images and packages. It does not update a running server or
install APKs on devices. Live deployment needs an explicitly selected environment,
its access mechanism, and its backup/rollback procedure.

## System app store and shared update artifacts

The System app store checks stable GitHub Releases from the curated publisher repositories. The launcher's signed suite APK updates System and all bundled apps together. Standalone FreeCell is a separate APK; feature-module AAR files are not offered as installs.

For a manually signed release, use the existing client signing identity, an increasing version code and a version name matching the GitHub tag. Publish one universal signed APK and its SHA-256 checksum on the launcher release. Publish that identical APK through the server's manual release API with `server/tools/publish_android_release.py` from the server repository. Verify the server receipt and authenticated download against the GitHub artifact hash. A GitHub release does not by itself update a running server.

The 0.2.x suite and initial standalone FreeCell APK use the existing Android development signing identity for compatibility. Keep that key private. Production signing needs a deliberate migration; changing the certificate prevents in-place updates. CI artifacts remain unsigned until the four signing secrets above are configured. The store rejects unsigned artifacts and releases without GitHub's SHA-256 asset digest.

From 0.2.1, the store pins the current experimental certificate for first installs as well as updates. Automatic key rotation is not supported; a future production signing identity needs an explicit migration.

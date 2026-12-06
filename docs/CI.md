# CI and releases

## Workflows

- `.github/workflows/ci.yml` - runs on pull requests and pushes to `main`. JDK 21 (Temurin), Gradle cache via `gradle/actions/setup-gradle`, installs Android platform 37.1 if the runner lacks it, then runs `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`. Test and lint reports are uploaded as an artifact on failure. Read-only permissions. GitHub Actions sets `CI=true`, and `WorkoutSummaryViewModelTest` skips itself when `CI` is set (it stalls now and then on runners only), so run `:app:testDebugUnitTest` locally before every PR.
- `.github/workflows/release.yml` - runs when a `v*` tag is pushed (or manually via `workflow_dispatch` with an existing tag). Decodes the keystore, builds a signed release APK and AAB, verifies the APK signature with `apksigner`, and creates a GitHub Release with:
  - `TrainingLoop-<version>.apk`
  - `TrainingLoop.apk` (stable name: `https://github.com/PersonaN1/TrainingLoop-Android/releases/latest/download/TrainingLoop.apk`)
  - `TrainingLoop-<version>.aab`
  - `SHA256SUMS.txt`

  Release notes come from the annotated tag message, or are generated if the tag is lightweight. The workflow fails early if any signing secret is missing and always deletes the decoded keystore.

Actions are pinned by commit SHA with the version in a comment.

## Repository secrets

| Secret | Value |
| --- | --- |
| `TRAININGLOOP_KEYSTORE_BASE64` | Base64 of the release keystore |
| `TRAININGLOOP_KEYSTORE_PASSWORD` | Keystore password |
| `TRAININGLOOP_KEY_ALIAS` | Key alias |
| `TRAININGLOOP_KEY_PASSWORD` | Key password |

```
base64 -i ~/Keys/trainingloop/trainingloop-release.jks | gh secret set TRAININGLOOP_KEYSTORE_BASE64
gh secret set TRAININGLOOP_KEYSTORE_PASSWORD
gh secret set TRAININGLOOP_KEY_ALIAS
gh secret set TRAININGLOOP_KEY_PASSWORD
```

The workflow passes `TRAININGLOOP_KEYSTORE_FILE` (path to the decoded keystore), `TRAININGLOOP_KEYSTORE_PASSWORD`, `TRAININGLOOP_KEY_ALIAS` and `TRAININGLOOP_KEY_PASSWORD` to Gradle as environment variables. Keep the keystore backed up outside the repo: losing it means users cannot update the app.

## Cutting a release

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`, merge to `main`.
2. Tag and push (annotated tag; its message becomes the release notes):

   ```
   git tag -a vX.Y.Z -m "Release notes here"
   git push origin vX.Y.Z
   ```

3. Check the Release workflow run and the new GitHub Release.

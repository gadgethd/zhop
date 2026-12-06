# Contributing

Thanks for helping Zhop.

## Before opening a PR

- Open an issue first for anything larger than a bug fix or documentation change.
- Keep PRs focused. One concern per PR.
- Add or update unit tests for behaviour changes.
- Run `./gradlew :app:testDebugUnitTest :app:assembleDebug`.
- Include the exact verification command and its result in the PR description.

## Code style

- Kotlin, 4-space indent, trailing commas.
- Compose UI: keep screens stateless where practical; state belongs in view models.
- Drivers: never put Android types in `driver/api`; new printer families implement `PrinterDriver`.
- No analytics, tracking, or network calls outside the LAN.

## Commit messages

Use a short imperative subject, e.g. `fix: map paused state for Bambuddy` or `feat: add AMS tray load`.

## Licence

By contributing you agree that your contribution is licensed under GPL-3.0-or-later.

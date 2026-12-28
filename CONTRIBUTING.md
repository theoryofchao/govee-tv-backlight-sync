# Contributing

Fork the repository, create a branch from `main` and open a pull request against `main`.
Explain the problem, what changed and how you tested it. Keep unrelated changes separate.
The maintainer reviews and merges changes.

- Run `./build.sh --test` with JDK 17 for the Java tests. Add a regression test for fixes when possible.
- Run `./build.sh` for Android changes. The [setup guide](docs/setup.md) covers SDK installation,
  the synthetic video test and a full test with a strip. CI builds a fresh debug APK and verifies its signature.
- Say which checks you ran and which need hardware. For device reports, include the Android version,
  model and expected versus actual behaviour. An emulator cannot confirm physical LED placement.
- Check `git diff --cached` and your Git author email before committing. Use a GitHub noreply address
  if you want to keep your email private. Leave out keys, device IDs, network addresses, account
  details, screenshots of personal content and raw logs. Use synthetic test data.

## Review and merging

Target `main` from a topic branch in your fork. For a new device or a large change,
open an issue first so we can agree on the expected behaviour and test setup.

The maintainer reviews the diff, resolves questions with the contributor and manually
squash-merges accepted changes. A passing build is one part of that review. Fork builds
may wait for the maintainer to approve the workflow run. If asked to update your branch,
incorporate the latest `main` in your fork and rerun the tests.

Keep screen processing local and in memory. Avoid cloud services, accounts and telemetry.
Explain any changes to permissions, network access, ADB, Bluetooth, stored data, dependencies
or CI in the pull request. Report vulnerabilities through [the security policy](SECURITY.md).

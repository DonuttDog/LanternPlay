[简体中文](CONTRIBUTING.md) | English

# Contributing

Issues and pull requests are welcome, in English or Chinese.

## Reporting a problem

Use an [issue template](https://github.com/DonuttDog/LanternPlay/issues/new/choose). Include the version (Settings → About), your phone model and system version, and the steps to reproduce the problem.

Look over logs and screenshots before you post them. They can contain file names, folder paths, pairing codes and IP addresses. Don't open a public issue for a security problem; see [SECURITY.en.md](SECURITY.en.md).

## Changing code

For a larger change, open an issue first so your work doesn't go to waste. The [roadmap](docs/路线图.md) (in Chinese) lists what has been decided against, and why.

1. Set up your environment as described in [Building](docs/en/building.md) and get the tests to pass once.
2. Fork the repository and branch off the latest `main`. Keep each branch to one thing.
3. Read the [architecture notes](docs/架构.md) (in Chinese) before you start. Each rule lives in one place, and both the phone and the desktop player ask it.
4. Run the checks for what you changed:

   | Changed | Checks |
   |---|---|
   | `server/` | `gofmt -l .` prints nothing, `go vet ./...`, `go test ./...` |
   | `android/` | `:shared:test :desktop:test :app:testDebugUnitTest :app:lintDebug` |
   | API output, `testdata/` | Both of the above, and regenerate the API samples |
   | Documentation only | None |

5. Open a pull request and follow the template. Nobody can push to `main` directly. The checks above run on every pull request and have to pass before it can be merged.

A few conventions:

- Code comments, commit messages and documentation in this repository are in Chinese. If you don't write Chinese, English is fine. The first line of a commit message says what changed, in words that make sense without reading the code.
- When fixing a bug, find the cause first, and add a unit test where you can.
- When a feature changes, update the [user guide](docs/en/guide.md) in the same pull request. The Chinese and English versions are changed together; if you only know one of the languages, say so in the pull request.
- Interface texts don't go in the code. Add the Chinese and the English together; see [translation](docs/翻译.md) (in Chinese).
- Keep `Modifier.tag("…")` in the interface code. The tests in `android/smoke` use it to find controls.
- Don't change `VERSION`. That only happens in a release.
- If you bring in someone else's code, note the source and license in the file and add it to [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The license has to be compatible with GPL-3.0.

Contributions are licensed under the project's [GPL-3.0](LICENSE).

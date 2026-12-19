# Contributing to MackDex

Thanks for wanting to help. MackDex is created and maintained by Mayank Sarathe (Dynamic_Mack). It is open source under the GNU GPL v3, and every change goes through the maintainer.

## The rules

1. **The maintainer decides what is merged.** Nothing reaches `main` without the maintainer's review and approval. Nobody else can push to `main`, force-push it or delete it.
2. **Talk first for anything big.** Open an issue (or ask on [Discord](https://discord.gg/jEbw6UYEkN)) before starting a large feature, a redesign or a refactor, so work is not wasted. Small bug fixes can go straight to a pull request.
3. **One pull request, one change.** Keep it focused and explain what it does and how you tested it, including the device and Android version.
4. **Licence.** By sending a pull request you agree that your contribution is licensed under the GNU GPL v3, like the rest of MackDex, and that you wrote it or have the right to share it. Sign your commits off (`git commit -s`) to say so.
5. **No secrets and no one else's code.** Never commit keys, passwords, tokens or personal data. Do not copy code from projects whose licence is not GPL-v3 compatible. Keep the credits in [NOTICE](NOTICE) intact.
6. **Match the project.** Follow the style of the surrounding code. New text goes in `strings.xml`. A change that is visible on screen must work in all four layouts (macOS, Windows 11, Windows 10, ChromeOS) or say clearly which it covers.
7. **Be kind.** Be respectful in issues, pull requests and chat. Harassment or spam gets you blocked.

## How to contribute

1. Pick or open an issue.
2. Fork the repository and create a branch: `git checkout -b my-change`.
3. Make your change and build it: `./gradlew assembleDebug`.
4. Commit with a clear message: `git commit -s -m "Fix the dock clipping on rotation"`.
5. Push to your fork and open a pull request against `main`.
6. The maintainer reviews it. Answer comments and push fixes to the same branch. When it is approved it is merged.

## Releases

Only the maintainer builds and signs releases. APKs from anywhere else are not official.

## Questions

Ask on [Discord](https://discord.gg/jEbw6UYEkN) or open an issue.

# Pocket Office — Launcher

Android launcher and application shell that assembles the Pocket Office feature modules.

Part of [Pocket Office](https://github.com/tader/pocket-office-launcher), an experimental Psion/EPOC-inspired office environment for Android 8.1 and later.

## Checkout and build

After cloning this launcher, run `./scripts/checkout-components.sh` to clone missing sibling components without changing existing checkouts.

Clone the required repositories beside this one, keeping their names:

```sh
git clone https://github.com/tader/pocket-office-launcher.git
git clone https://github.com/tader/pocket-office-agenda.git
git clone https://github.com/tader/pocket-office-browser.git
git clone https://github.com/tader/pocket-office-chat.git
git clone https://github.com/tader/pocket-office-core.git
git clone https://github.com/tader/pocket-office-email.git
git clone https://github.com/tader/pocket-office-memo.git
git clone https://github.com/tader/pocket-office-mines.git
git clone https://github.com/tader/pocket-office-freecell.git
git clone https://github.com/tader/pocket-office-sheet.git
git clone https://github.com/tader/pocket-office-ssh.git
git clone https://github.com/tader/pocket-office-system.git
git clone https://github.com/tader/pocket-office-toolkit.git
git clone https://github.com/tader/pocket-office-word.git
cd pocket-office-launcher/android
./gradlew :suite:assembleDebug
```

Requires JDK 17, Android SDK 36 and the checked-in Gradle wrapper. Set `ANDROID_HOME` or an untracked `android/local.properties`. Native builds also require Rust with `aarch64-linux-android` and `x86_64-linux-android` targets, NDK 28.2.13676358 and CMake 3.22.1.

The server is separate: [pocket-office-server](https://github.com/tader/pocket-office-server). Server URL and credentials are configured at runtime.

## Components

- [toolkit](https://github.com/tader/pocket-office-toolkit)
- [core](https://github.com/tader/pocket-office-core)
- [agenda](https://github.com/tader/pocket-office-agenda)
- [browser](https://github.com/tader/pocket-office-browser)
- [chat](https://github.com/tader/pocket-office-chat)
- [email](https://github.com/tader/pocket-office-email)
- [memo](https://github.com/tader/pocket-office-memo)
- [mines](https://github.com/tader/pocket-office-mines)
- [freecell](https://github.com/tader/pocket-office-freecell)
- [sheet](https://github.com/tader/pocket-office-sheet)
- [ssh](https://github.com/tader/pocket-office-ssh)
- [system](https://github.com/tader/pocket-office-system)
- [word](https://github.com/tader/pocket-office-word)
- [server](https://github.com/tader/pocket-office-server)

Local configuration, credentials, device data, screenshots and build outputs are excluded. This is a source snapshot of work in progress.

## CI and release delivery

GitHub Actions checks every branch and pull request. Release Please manages versioned releases and artifact delivery. See [CI/CD, dependency pins, signing, and server images](https://github.com/tader/pocket-office-launcher/blob/main/docs/ci-cd.md).

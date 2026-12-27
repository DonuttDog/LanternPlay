[简体中文](SECURITY.md) | English

# Security

If you find a vulnerability, please [report it privately](https://github.com/DonuttDog/LanternPlay/security/advisories/new) on GitHub instead of opening a public issue. Include the version, the steps to reproduce it and what an attacker could do. English and Chinese are both fine.

Only the latest version gets fixes. There are no separate patches for older versions.

## What counts

- A device that isn't paired can read media, the pairing code or tokens.
- A phone can see a library that isn't shared with it, or a subfolder that is only visible on the PC.
- A locked private library shows its contents in the interface, notifications or logs.
- Someone on the local network or the internet can impersonate the PC, or make the phone send its credentials to someone else.

## What doesn't

- Someone who can sign in to the Windows account opens the files directly. Private libraries are only hidden inside the player and aren't encrypted. See the [user guide](docs/en/guide.md).
- The admin page, opened on the PC itself, shows the names of all libraries.

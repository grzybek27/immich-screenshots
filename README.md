# Immich Screenshots

[![Release](https://img.shields.io/github/v/release/grzybek27/immich-screenshots)](https://github.com/grzybek27/immich-screenshots/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
![Minecraft 1.7.10](https://img.shields.io/badge/Minecraft-1.7.10-62b47a)
![Forge](https://img.shields.io/badge/loader-Forge-orange)

**Press F2, and your Minecraft screenshot is in your [Immich](https://immich.app) album.**

A client-side mod for Minecraft 1.7.10, made for [GT New Horizons](https://www.gtnewhorizons.com). It uploads in the background and always keeps the original file on your disk.

| In the chat | Settings |
| --- | --- |
| ![Chat messages with links to uploaded screenshots](docs/chat.png) | ![Settings screen after a successful connection test](docs/settings.png) |

## Features

- **Automatic upload** of every new screenshot, with a clickable link in the chat.
- **Two ways to connect:** your own API key, or just a shared album link. Friends need no Immich account.
- **Useful descriptions:** world or server, player, dimension, position and biome. You can turn them off.
- **Nothing gets lost:** if the server is down, screenshots wait in a queue, even after a restart.
- **Import** of the screenshots you already have.
- **Settings screen** with a connection test. The API key and the secret part of the link are hidden on screen.
- English and Polish translations.

## Installation

1. Download `immichscreenshots-1.1.1.jar` from the [latest release](https://github.com/grzybek27/immich-screenshots/releases/latest). You do not need the `-dev` and `-sources` files.
2. Put it in the `mods` folder of your instance. The Minecraft server does not need the mod.
3. Start the game, enter a world and type `/immich`.

## Connecting to Immich

### With an API key

Best for your own account.

1. In Immich, open **Account Settings > API Keys** and create a key with these permissions: `asset.upload`, `album.read`, `album.create`, `albumAsset.create`.
2. In the game, enter the server address, the key and an album name.
3. Click **Test connection**, then **Save**.

The album is created with the first upload if it does not exist.

### With a shared album link

Best for a group of friends.

1. The album owner creates a shared link in Immich, allows uploads and sets **no password**.
2. Everyone else pastes the whole link (`https://…/share/…` or `https://…/s/…`) into the address field and clicks **Save**.

Good to know:

- Uploaded photos belong to the owner of the link and use the owner's storage.
- Anyone with the link can add photos, and can usually see the album, including positions and server addresses in the descriptions.
- `/immich import` sends all old screenshots again each time. Immich drops the duplicates.

## Commands

| Command | What it does |
| --- | --- |
| `/immich` | Opens the settings |
| `/immich import` | Uploads old screenshots. With an API key, it skips those already in Immich or in its trash |
| `/immich status` | Shows how many screenshots are waiting |
| `/immich retry` | Retries waiting uploads right away |

## Compatibility

| | |
| --- | --- |
| Minecraft | 1.7.10 with Forge 10.13.4.1614 |
| Modpack | Loads in GT New Horizons 2.9.2 on Java 25 |
| Immich | Works with a real Immich 4 server. Also written for versions 2 and 3, but tested there only against a simulated server, so please report any problems |

## Privacy and security

- The mod connects only to the Immich address you enter. It has no telemetry.
- The API key or link is stored as plain text in `config/immichscreenshots.cfg`. **Delete that file before sharing your instance.**
- Use an `https://` address outside your home network. With `http://`, others on the network could read the key.
- Every PNG file that appears in the `screenshots` folder is uploaded, including files you copy there yourself.

## Troubleshooting

| Problem | What to do |
| --- | --- |
| `HTTP 413` | Raise the upload size limit in your reverse proxy |
| The API key lacks a permission | Add the four permissions listed above |
| The album link does not work | Check that it has not expired, allows uploads and has no password |
| Uploads are paused | Fix the settings with `/immich`; saving them resumes uploading |

Still stuck? [Open an issue](https://github.com/grzybek27/immich-screenshots/issues) with the chat message and your Immich version. Remove your server address and link first.

## Building

You need JDK 25 and Git.

```
git clone https://github.com/grzybek27/immich-screenshots.git
cd immich-screenshots
./gradlew build
```

The mod appears in `build/libs`. `./gradlew test` runs only the tests.

## License

[MIT](LICENSE). The build setup comes from the GTNH example mod; see [NOTICE](NOTICE.md).

This is an unofficial fan project. It is not affiliated with Immich, GT New Horizons, Mojang or Microsoft.

<img src="packaging/icon/servercraft.png" alt="ServerCraft icon" width="96">

# ServerCraft

A desktop app that runs a modded Minecraft server on your own PC, so your friends can join
over the internet. It hosts packs from CurseForge. One is built in, ready to start:
[Vault Hunters Third Edition Remastered](https://www.curseforge.com/minecraft/modpacks/vault-hunters-third-edition-remastered).

> I made this project in about a day using agentic AI (mostly Opus 5.6). It's a cheap tool so that my friends and I could play together over the internet. There are bound to be bugs: please report them on the [Issues page](https://github.com/LRobles917/ServerCraft/issues). It uses Docker (or Podman on Linux), playit.gg and CurseForge, alongside Minecraft itself.

## Downloads

Latest version: **1.0.3**

| Platform | Download | Tested? |
| --- | --- | --- |
| Windows 10 and 11 (64-bit) | [ServerCraft-1.0.3-windows-x64.msi](https://github.com/LRobles917/ServerCraft/releases/download/v1.0.3/ServerCraft-1.0.3-windows-x64.msi) | Installs and opens in automated checks. Hosting on Windows isn't fully tested yet. |
| Fedora and similar (x86_64) | [ServerCraft-1.0.3-linux-x86_64.rpm](https://github.com/LRobles917/ServerCraft/releases/download/v1.0.3/ServerCraft-1.0.3-linux-x86_64.rpm) | Hosting works on Fedora with Podman. |
| Ubuntu, Debian, Mint (amd64) | [ServerCraft-1.0.3-linux-amd64.deb](https://github.com/LRobles917/ServerCraft/releases/download/v1.0.3/ServerCraft-1.0.3-linux-amd64.deb) | Installs and opens in automated checks on Ubuntu 22.04 and 26.04, and on Debian 12. |
| Mac with Apple Silicon | [ServerCraft-1.0.3-macos-arm64.dmg](https://github.com/LRobles917/ServerCraft/releases/download/v1.0.3/ServerCraft-1.0.3-macos-arm64.dmg) | Not on a real Mac yet. There is no Intel version. |

Checksums are in [SHA256SUMS](https://github.com/LRobles917/ServerCraft/releases/download/v1.0.3/SHA256SUMS),
and every version is on the [releases page](https://github.com/LRobles917/ServerCraft/releases).

**Version 1.0.3 and older only host one Vault Hunters server.** Other packs and several
servers need a newer version. Until one is listed above, [run it from source](#run-it-from-source).

The installers aren't signed, so Windows and macOS warn you the first time you open one.
The [hosting guide](docs/hosting.md#2-install-servercraft) shows how to get past that.

## What you need to host

- 16 GB of RAM or more, and about 10 GB of free disk space. Big packs and several servers
  [need more](docs/hosting.md#how-much-ram-and-disk-space).
- [Docker Desktop](https://docs.docker.com/desktop/) on Windows or Mac. On Linux, Podman
  with podman-compose, or Docker Engine.
- Your own free CurseForge API key. Setup links to the page where you get one.
- A free [playit.gg](https://playit.gg) account, if your friends aren't on your network.
  You don't need to open any ports on your router.

You don't need to install Java to host. Vault Hunters needs nothing else; for any other pack,
install it in the CurseForge app on the same PC first. Starting the server accepts the
[Minecraft EULA](https://aka.ms/MinecraftEULA) on your behalf, so read it first.

## Guides

- **[Hosting the server](docs/hosting.md):** install ServerCraft, set it up and start it.
- **[Joining the server](docs/joining.md):** what your friends install, and fixes for
  common connection errors.

## What it can host

| | Supported |
| --- | --- |
| Vault Hunters Third Edition Remastered 4.0.3 | Built in, and played on with a real game. |
| Any other CurseForge pack you have installed | Yes, from the author's server files. |
| A profile you put together yourself, or a pack without server files | Yes. ServerCraft builds the server files from your copy. |
| Mod loaders | Forge, NeoForge, Fabric and Quilt. |
| Packs from Modrinth and other places | Not yet ([#45](https://github.com/LRobles917/ServerCraft/issues/45)). |

Servers for other packs start and answer, but nobody has joined one with a real game yet.
Please [report](https://github.com/LRobles917/ServerCraft/issues) how it goes.

## What it does

- Downloads or builds the pack's server files and runs them in a container.
- Starts and stops the server, with a live log and a console.
- Keeps several servers, each with its own world and pack, and swaps between them at the
  same address.
- Suggests how much RAM to use, and lets you change it before each start.
- Manages the whitelist and operators.
- Connects friends through a playit.gg tunnel, including Simple Voice Chat.
- Can start the server by itself when your PC boots (Linux) or when you log in (Windows
  and Mac).

## Known gaps

- **No backups yet** ([#6](https://github.com/LRobles917/ServerCraft/issues/6)). Copy your
  world yourself; the hosting guide shows
  [how](docs/hosting.md#where-your-worlds-are-and-how-to-copy-one).
- **It can't move the server to a newer pack version yet**
  ([#7](https://github.com/LRobles917/ServerCraft/issues/7)). A server stays on the version you set it up with.
- **In 1.0.3, the first start can look frozen on Windows** for many minutes while the pack
  unpacks. Leave it running, because stopping it starts the unpacking over.

## Run it from source

You need Java 25 or newer, plus Docker or Podman as above.

```
git clone https://github.com/LRobles917/ServerCraft.git
cd ServerCraft
./servercraft.sh        # Linux and Mac
servercraft.bat         # Windows
```

The first run builds the app. To use it without the window, add
`--headless up`, `down`, `status` or `logs`. `--headless profiles` lists the
servers you have saved, and `--headless up --profile "<name>"` switches to one
of them and starts it. Stop the running one first: only one runs at a time.

---

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

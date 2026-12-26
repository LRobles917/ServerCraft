# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this project is

**ServerCraft**: a launcher that runs dedicated, modded Minecraft servers in a container, so
friends can join over the internet. It hosts any CurseForge instance on the PC (Forge,
NeoForge, Fabric or Quilt), keeps several servers and swaps between them; one runs at a time.
**Vault Hunters Third Edition Remastered** is built in and needs no instance. A server is made
from the pack author's server files, resolved by numeric CurseForge IDs, or from files
ServerCraft builds from the instance when there are none. The launcher generates the container setup and handles
the server's lifecycle (init, up, down, status, logs, console, backup, restore, update).
It runs on Linux, Windows and macOS: a friend hosts the built-in pack just by running the
app.

**Status (2026-12-26): #1 (spike), #2 (launcher scaffold), #3 (pack profile +
instance reading), #4 (settings + Compose generation), #5 (the window: setup and
server screens), #10 (the RAM control), #8 (friends over the internet: playit.gg
tunnel, joining guide, start at boot), #19 (installers), #21 (CurseForge download
redirect), #23 (sorting added mods), #25 (unpacking before the start) and the move to any pack
(#37–#44: several servers, any loader, any instance, swapping, building server files, guides)
done.** Joining a server for another pack than Vault Hunters with a real client is untested. The
work items are GitHub issues in `LRobles917/ServerCraft` (public). The repo root is the Gradle
project: `./servercraft.sh` opens the window, or runs `--headless
<up|down|status|logs|backup|profiles>` (backup arrives with #6); core types live in
`io.github.lrobles917.servercraft.core`,
per-OS paths in `paths`, the headless entry point in `headless`, each screen in
`screens/<name>` with its own `Service` (`setup`, `server`, `servers`), the pack model and the built-in
pack in `pack`, the CurseForge instance reader in `instance`, a minimal JSON parser in `json`, the
settings model and the RAM rules in `settings`, the saved servers in `profile`, the Compose/env writers in `compose`, the
server-files downloader in `download`, building server files from an instance in `serverfiles`, container-runtime detection in `runtime`, the
container commands, preflight, whitelist sync and the voice chat address in `server`,
start on its own per OS in `boot`, the theme preference in `theme`, and the window
plumbing (screen navigator, theme switcher) in `ui`. The friends' guide is
`docs/joining.md`, the host's is `docs/hosting.md`. Next up: #6 (backups), #7 (pack updates), #11 (Windows and macOS), later #45 (Modrinth and other
platforms).

## Decisions so far

- **Launcher (window chosen 2026-12-21):** a JavaFX desktop app that runs on Linux,
  Windows and macOS. Small bootstrap scripts (`servercraft.sh`, `servercraft.bat`) check
  for Java 25+ and open the app; the container-runtime check lives in the app (#5),
  because the runtime differs per OS. The window covers setup (API key, name, whitelist),
  the RAM
  setting (#10), Start/Stop, status, a live log and a console (#5). A `--headless` mode
  drives the same services for starting on boot (#8). Each screen is a `Screen` with its
  own `Service` (no JavaFX imports). Gradle (Kotlin DSL, wrapper 9.8.0), Java 25 toolchain,
  JavaFX 25 via `org.openjfx.javafxplugin`, JUnit 6 via the BOM, module and package
  `io.github.lrobles917.servercraft`, application name `servercraft`. Same setup as
  `~/Projects/gtaiv-happinessmp/app`.
- **Window look (decided 2026-12-22):** light theme by default, with a moon/sun button
  in each screen's header for dark mode, remembered in `launcher.json` in the config
  folder. Every colour in `servercraft.css` is an `-sc-*` variable overridden under
  `.root.dark`. The owner's screen is scaled ~1.25×, so screens must fit ~800 px tall,
  with the main action (Save, Start) outside any scroll area.
- **Whitelist and operators (decided 2026-12-22):** the launcher's lists are the source
  of truth. When the server comes up, and again on returning from Settings while it
  runs, `PlayerListSyncService` adds missing names and removes extra ones over the
  console (names checked as 3–16 letters, digits or `_`). A name added only from the
  console is removed at the next sync.
- **Cross-platform hosting (decided 2026-12-21):** the friend who hosts is not on Linux.
  The app detects the container runtime per OS (Podman or Docker on Linux; Docker Desktop
  with WSL2 on Windows; Docker Desktop on macOS) and checks that its engine answers, since
  `docker --version` works with Docker closed (#30), uses per-OS data directories (#2),
  ships installers per OS (#11), and works with no CurseForge instance: the pack is
  built in by numeric IDs (#3) and setup asks for the user's own API key.
- **Runtime (confirmed 2026-12-21):** Compose, run with Podman on Linux
  (`podman compose` → podman-compose 1.6.0). On Windows and macOS the same file runs
  under Docker Desktop's `docker compose`; the app writes mount options per OS (`:Z` only
  on Linux, where SELinux is enforcing). Before every `up`, Start removes the stopped
  `servercraft` and `servercraft-playit` containers (Podman only, never `--force`):
  podman-compose 1.6.0 hangs forever when `compose.yaml` changed and an old container is
  still there (#37). Kubernetes is an optional later target (#9),
  generated from the same settings model.
- **Server image (decided in #1):** `itzg/minecraft-server:java17` with `TYPE=FORGE`
  and the pack team's **official server-files zip** as `GENERIC_PACK`. For 4.0.3 that is
  file `10203038`, which the instance records as `alternateFileId`.
  `TYPE=AUTO_CURSEFORGE` does not work with the owner's key. Details and the working
  setup: `docs/spike-findings.md`, `spike/route-a.compose.yaml`.
- **Unpacking the pack (decided in #25):** ServerCraft unpacks the server-files zip into
  the data folder before the container starts (`ServerFilesUnpackService`). The image's own
  unpack makes about 2.3 million small reads and writes, which takes many silent minutes over
  Docker Desktop's shared folders. It writes the image's own `manifest.txt` and
  `.generic_pack.sum` (last), so the image skips the step. Where the data folder isn't
  writable (rootless Podman, after the first start) the image still does it. It must run
  before `VoiceChatAddressService`: the pack ships an empty `voice_host`.
- **Packs (decided in #40):** a pack is a `PackDefinition` and comes from a `PackSource`; the
  built-in one is `BuiltInPackSource`. The definition holds everything that differs between
  packs: IDs, loader (`ModLoader`), Java version, the pack's own world types, RAM guidance
  and whether it has Simple Voice Chat. Nothing else may assume Vault Hunters, and its
  `compose.yaml` must stay the same line for line (`ComposeWriterServiceTest`). The word
  *profile* is kept for the server profiles of #39.
- **Saved servers (decided in #39):** a profile is one server: its name, world, RAM, world
  type, message of the day, whitelist, operators, difficulty and view distance.
  `ProfileStoreService` keeps each in `profiles/<id>/profile.json` in the config folder;
  `host.json` holds what they share (ports, tunnel addresses) and which one is active. The
  CurseForge key, the playit.gg key, the theme and `mod-sides.json` are shared too. One server
  runs at a time, so friends keep the same address, and `data/compose.yaml` is always the
  active one's. `ServerSettings` is the merged view of both files.
  - Get the world folder only from `ProfileStoreService.getHostPaths(profile)`, and load the
    active profile again for each action: `--headless up --profile` can change it while the
    window is open.
  - Switch only through `ProfileSwitchService`: it refuses while a server runs, or when it
    can't tell.
  - The first server's world stays in `data/data`; the others get `data/servers/<id>/data`.
    Under Podman the folder belongs to the container's user, and Linux refuses to move it to
    another parent folder. An ID never changes, not even on a rename.
  - `server.json` (before #39) becomes the first profile the first time it is needed, and is
    then left alone for an older ServerCraft. `host.json` is written last, so an interrupted
    conversion runs again.
- **Any CurseForge instance (decided in #41):** the pack is worked out once, when it is
  chosen, and stored as `pack` in `profile.json`. Start uses only that, so it needs no
  instance and a server never changes pack on its own.
  - `ProfilePackService.ensurePack` fills it in for a server saved before #41;
    `findInstanceChange` compares with the instance. The server screen shows the difference
    and puts added mods on the server when asked; another pack version is only mentioned (#7).
  - Saving Setup never touches the stored pack while the same instance is chosen. A server
    whose world folder isn't empty refuses another pack.
  - `InstanceReaderService` takes the loader from `baseModLoader.type`, checked against the
    manifest, and the server files from `serverPackFileId`, then `alternateFileId`. Only
    enabled mods count (CurseForge category class 6), so shaders and resource packs never get
    asked about.
  - Every pack but the built-in one starts from its own `server.properties`: difficulty, view
    distance and `WorldType.FROM_PACK` are left out of `compose.yaml` while empty.
  - `InstanceFinderService` lists the instances from the CurseForge app's `storage.json`.
    That file also holds the sign-in: read only `minecraftRoot`, never log the rest. Its
    Windows and macOS places are untested (#11).
  - `CURSEFORGE_FILES` also downloads mods CurseForge gives no download link for.
- **The Servers screen and swapping (decided in #42):** the server screen's title is the active
  server, with a *Switch server* menu; *All servers…* opens a card for each.
  - `ServerSwapService` checks the wanted server first, stops the running one, then switches.
    A stop that fails switches nothing. Starting is the usual Start, and *Switch back* stays
    until the new server runs.
  - `SetupTarget` says what the setup form is about: the first server, a saved one, or a new
    one. Its *This PC* part (keys, ports, tunnel) is shared by every server. `compose.yaml` is
    only rewritten when the saved server is the active one.
  - Copy, delete and measure a server's folder only through `WorldFolderService`: under Podman
    that is `podman unshare`. A copy becomes a server only when it is complete
    (`prepareProfile`, copy, `addProfile`), and a deletion removes the folder before the
    profile, so one that stopped halfway can be repeated. The active server can't be deleted.
  - `JoinTextService` writes *Copy for friends*. Links use
    `curseforge.com/projects/<id>`, so no slug is needed.
- **Packs without the author's server files (decided in #43):** ServerCraft builds the zip
  from the instance (`ServerFilesBuildService`), and from there it is treated like a
  downloaded one. Its `ServerFiles` has file ID 0, and it is
  `data/built-server-files/<sha1>/server-files.zip`. Get any zip's place only from
  `HostPaths.getServerFilesZip`.
  - `ModSideSuggestionService` suggests a side for every mod: the owner's answer, the
    built-in list, the jar, the server image's list (`client-mod-slugs.json`), CurseForge's
    tags, otherwise the server. Nothing is built until the owner confirmed the whole list, and
    `mod-sides.json` only keeps the answers that settle or change something. This replaces
    "never guessed" with "suggested, then confirmed".
  - Only `CONTENT_FOLDERS` and the mods go in, never links or sign-in files. The same input
    always gives the same zip. Each jar must match the SHA-1 CurseForge recorded, and carries
    `project:file` as its zip comment, so a mod can be taken out once the instance is gone.
  - The zip must stay readable for everyone: the container reads it as another user.
  - Every profile the owner put together has project ID 0. Compare packs with
    `isSamePackAs` or `canShareWorldWith`, never by ID alone.
  - `findInstanceChange` compares IDs only; `ServerRebuildService` sorts and builds again, by
    default after a copy of the server. Another Minecraft version is refused.
  - `StartFailureService` reads the log when such a server ends before it ran, and names the
    mod to leave out or the left-out library to put back. A missing library ends with exit
    code 0, so the sign is `mc-server-runner Done`, not the failure line.
- **Guides (decided in #44):** the README and both guides are written for any pack. What only
  Vault Hunters needs (Carry On, Armor Auto Swap, `scripts`, its voice keys) stays in its own
  section of `docs/joining.md`.
- **Java version (#40):** `JavaVersionService` asks Mojang's version list once, when a pack is
  chosen; the answer picks the image tag (`java8` to `java25`) and is kept in the definition.
- **World type names (#40):** Minecraft 1.19 renamed `default` to `minecraft:normal` and
  `largeBiomes` to `minecraft:large_biomes`. With a name it doesn't know the server only logs
  a warning and makes a normal world, so always go through `WorldType.getLevelTypeFor`.
- **World type (decided 2026-12-21): Sky Vaults** — `LEVEL_TYPE=the_vault:sky_vaults`,
  verified on a fresh world in the spike (~60 s to `Done`; the world's `level.dat`
  records the generator). It only matters when the world is first created.
- **Mod source:** CurseForge API key, stored only in `.env`. The key gets 403 on CurseForge
  **search**, so always refer to projects and files by **numeric ID, never by slug**
  (e.g. `CURSEFORGE_FILES=274259:5141758` for Carry On). The pack definition is
  built in (project `1503412`, pack file `10203019`, server files `10203038`, both-sides
  mods `274259:5141758` and `1023364:5766975`), so a friend with no CurseForge instance
  hosts the same server (#3).
- **Added mods (decided in #23):** every mod added to an instance needs a side (server,
  client, both or shaderpack), by numeric project ID. The built-in list is
  `pack/mod-sides.json` in the resources; the owner's answers are `mod-sides.json` in the
  config folder and win over it. Saving Setup shows the mods in neither
  with a suggestion (`ModReviewDialog`), and the pack is resolved before anything is written, so a refused or
  cancelled save changes nothing. Always build the resolver with
  `PackResolutionService.createForConfigDirectory`, or the owner's answers are ignored.
- **Players:** friends over the internet, so the server is whitelisted, in online mode,
  and never publishes RCON. See #8.
- **Reach (decided in #8): a playit.gg tunnel**, no router port forward and no firewall
  change. The agent runs in the same `compose.yaml` whenever a key is stored. A holder
  container `network` (alpine) owns the network namespace and the published ports;
  `minecraft` and `playit` join it with `network_mode: "service:network"`, so either can
  restart alone. Start runs `up -d --remove-orphans`, so removing the key also removes
  the agent. The agent's secret key is `<data>/playit-secret-key` (mode 600, never
  printed), mounted read-only and read through `SECRET_KEY_FILE`. The tunnels'
  local address is `127.0.0.1` with the container ports 25565/tcp and 24454/udp.
  playit routes on the hostname in the handshake, so friends type the name, never an IP.
  Every Start rewrites Simple Voice Chat's `voice_host` to the voice tunnel's resolved
  **IPv4**:port (`VoiceChatAddressService`, through `podman unshare` when the file is
  owned by the container user). Linux clients on 1.18.2 need
  `-Djava.net.preferIPv4Stack=true`, because Netty epoll fails on IPv6. Friends install
  the official pack plus Carry On and Armor Auto Swap by hand (`docs/joining.md`).
- **Installers (decided in #19):** `./build-installers.sh` fills `dist/` (gitignored) with
  the `.msi`, `.rpm`, `.deb` and `.dmg`, both guides and `SHA256SUMS`. GitHub Actions
  (`installers.yml`) builds each on its own OS, because jpackage can't build for another
  one, then installs, opens and uninstalls it (`packaging/check`). On a PR the Mac job
  needs the `mac-installer` label. `./gradlew packageInstaller` builds this OS's alone.
  They are always built from **Temurin 25**: Fedora's JDK links its config and
  certificates into `/etc`. The version stays at 1.0.0 or above (jpackage refuses a Mac
  version starting with 0), and `--win-upgrade-uuid` never changes, or updates stop
  replacing the old version. Windows installs to `%LOCALAPPDATA%\ServerCraftApp`:
  uninstalling deletes the whole install folder, and `%LOCALAPPDATA%\ServerCraft` holds
  the cache. The installers are unsigned.
- **README downloads (#34):** publishing a release runs `readme-downloads.yml`, which points
  the README's links at it and commits that to `main`. Attach the installers and
  `SHA256SUMS` before publishing (`gh release create` with the files does), and don't edit
  the versions in the README by hand.
- **Entry point (#19):** `ServerCraftMain`, which must never extend JavaFX's
  `Application`: Java would start JavaFX before `main`, and `--headless` would fail with
  no display, such as at boot before login.
- **Start on its own (decided in #8):** a *Start when this PC boots* switch in the server
  screen (`BootStartService`). On Linux it is the systemd user unit `servercraft.service`:
  oneshot with RemainAfterExit, `ExecStart=servercraft.sh --headless up`, `ExecStop=…
  down` (so a shutdown saves the world), `Restart=on-failure` every 60 s, at most 10 an
  hour. Linger is turned on too, so it starts before login, and turned back off only if
  ServerCraft turned it on. On macOS it is a LaunchAgent and on Windows a script in the
  Startup folder (Task Scheduler's logon trigger needs admin rights); both start at login
  and are untested until #11. The bootstrap scripts export `SERVERCRAFT_LAUNCHER` so the
  app knows what to run. Headless `up` waits for the console (up to 10 minutes), then
  syncs the whitelist and operators; a sync that can't run is a warning, not a failed
  start. Verified 2026-12-22: the server and tunnel came back after a reboot (once logged in;
  starting before login works since #19).
- **Memory (#10):** a value the owner sees and can change before every launch. By default
  it is suggested from free RAM: `MemAvailable` minus 3 GB, rounded down and clamped to
  4–12 GB. Every Start (window or headless) re-reads free RAM and rewrites `compose.yaml`
  (`StartPreparationService`), so the container runs with the amount the owner just saw;
  `--headless up --memory <n>G` wins over everything, and `up` on a running server
  changes nothing. The container is capped at the heap + 2 GB; the JVM uses about 1.1 GiB above
  the heap when idle. These are Vault Hunters' numbers, kept in its `MemoryGuidance` (#40).
  Another pack is suggested up to what its author recommends, warned below that, and capped at
  the heap + 3 GB (443 mods used 1.9 GiB beyond the heap, #38). Windows and macOS have no `/proc/meminfo`, so there the limit is the
  container engine's total memory (`docker info`) minus 1.5 GB: 6 GB on a 16 GB Windows PC
  (#31). If neither can be read, it is 8 GB. Priority: `--memory` flag, then the
  `SERVERCRAFT_MEMORY` env var, then `server.memory` in the settings file (unless `auto`),
  then the suggestion.

## Source instance

`~/Games/Minecraft_Mods/Instances/Vault Hunters Third Edition - Remastered`

- Pack 4.0.3: CurseForge project `1503412`, file `10203019`. Forge `40.3.11`, Minecraft
  `1.18.2`, so the server needs Java 17 (the container provides it).
- `minecraftinstance.json` (installed mods, loader) and `manifest.json` (the pack's 162 mods)
  are the inputs. Five add-ons were put on top of the pack: Carry On and Armor Auto Swap
  (both sides: Forge refuses the login if the server lacks Armor Auto Swap, as found in
  #1), Automatic Tool Swap and JJElytraSwap (client-only), and the Solas shaderpack
  (left out by its category).
- `scripts/` (42 CraftTweaker `.zs` files in 4.0.3) must be on the server and identical
  to the clients'. The server-files zip includes it. CurseForge profile codes drop it, so
  never rely on one to give a client its scripts.
- Simple Voice Chat is in the pack: the server needs **UDP 24454** as well as
  **TCP 25565**.
- Never write to the instance. ServerCraft only reads it.

## Host facts (the main Fedora machine)

- Podman 6.2.1 with podman-compose 1.6.0 (no Docker).
- SELinux is enforcing: bind mounts need the `:Z` label.
- Host Java is 25, which runs the launcher, not the server.
- 31 GiB RAM shared with the desktop (and the game client, if played on the same machine).
- The friend who may host instead is **not on Linux** (Windows, possibly macOS), so
  nothing may assume Linux (#11).

## Secrets and data

- `.env` holds `CF_API_KEY` and the RCON password. It is gitignored, written with mode
  600, and never overwritten once it exists. CurseForge keys contain `$`, so the key is
  written single-quoted (`CF_API_KEY='…'`), which Compose and podman-compose 1.6.0 read
  literally (checked in #1). Never print the key, and never put it in an issue, commit
  or log.
- `data/` (world, mods, configs) and `backups/` are runtime state and are gitignored.

## Code style

Follow the global rules in `~/.claude/CLAUDE.md` (verb-noun names, `getX()`/`isX()`,
one public class per file, `final` fields, constructor injection, Javadoc on public APIs).
Services hold all logic and return result types (success or a user-facing error) instead
of throwing to the CLI. The top-level handler turns anything unexpected into a readable
message plus a log entry.

## Git, issues and PRs

- Project suffix: **`-sc`**. Work is tracked as GitHub issues in `LRobles917/ServerCraft`
  (private).
- Planning starts with the issues: check the existing ones and create an issue for every
  work item that lacks one, before any branch or worktree is made. Issue titles start with
  `#<issue> ` (e.g. `#3 Read the CurseForge instance`). Create the issue, then add the
  number with `gh issue edit`.
- One branch per issue, named `lr<issue>-sc` (e.g. `lr1-sc`).
- The PR title and the final squash-merge commit subject end with `(lr<issue>-sc)`, with
  the issue number and no `#`. Example: `Generate compose.yaml from ServerSettings (lr4-sc)`.
  The PR body links the issue with `Closes #<issue>`.
- PRs are squash-merged into `main`, so each issue lands as one commit carrying its tag.

# Spike findings (#1): Vault Hunters 3 Remastered 4.0.3 in a container

Run on 2026-12-21 on the main Fedora machine with Podman 6.2.1, podman-compose 1.6.0 and
`itzg/minecraft-server:java17` (built 2026-12-21, revision `eb7a415`). The Compose files
used are in `spike/`.

## Result

- **Route A, the pack team's official server files, works.** ServerCraft generates this
  route (#4).
- **Route B, `TYPE=AUTO_CURSEFORGE`, does not work with the owner's API key**, because the
  key may not use CurseForge search. See [The API key](#the-api-key).

## Route A: the official server-files zip (chosen)

### The zip

- CurseForge file `10203038`, `Vault-Hunters-3rd-Edition-remastered-4.0.3-server-files.zip`,
  297,152,980 bytes, SHA-1 `a159891b8ac75dbca806250388b4ab4f04f82442`.
- CurseForge doesn't flag it as a server pack (`isServerPack: false`, and the client file's
  `serverPackFileId` is empty). But its `parentProjectFileId` is the client file `10203019`,
  and the instance's `minecraftinstance.json` records it as
  `installedModpack.installedFile.alternateFileId`. So the instance reader (#3) can find it
  without a search.
- What's in it: `mods` (161 jars), `config`, `defaultconfigs`, `scripts` (CraftTweaker),
  `vhsmp`, `patchouli_books`, a few client-only folders, and setup scripts for all three
  OSes: `vh-setup-unix.sh`, `vh-setup.bat` and `vh-setup-powershell.ps1` (the pack is
  meant to run on Windows too).

### What the setup script does, and how the image covers it

ServerCraft never runs `vh-setup-unix.sh`. The image covers everything it does:

| `vh-setup-unix.sh` | In the container |
| --- | --- |
| Finds Java 17 | The `java17` image |
| Downloads and runs the Forge 40.3.11 installer | `TYPE=FORGE`, `VERSION=1.18.2`, `FORGE_VERSION=40.3.11` |
| `allow-flight=true`, a MOTD | `ALLOW_FLIGHT=TRUE`, `MOTD` |
| Asks "Sky Vaults?" and sets `level-type` to `the_vault:sky_vaults` or `default` | `LEVEL_TYPE` (only matters when the world is first created) |
| Turns Terralith off for Sky Vaults, on otherwise | Not needed: 4.0.3 has no Terralith jar |
| Deletes `legendarytooltips`, `torohealth` and `rubidium` jars | Not needed: none are in 4.0.3 |
| Writes `eula.txt` | `EULA=TRUE` |

### Mods compared with the client instance

The server has every mod in the client except **Oculus** and the owner's four additions.
Client-side mods such as Embeddium, FancyMenu, PackMenu, ReAuth, Controlling and
MouseTweaks stay in the zip and load on the server without errors.

The owner's additions that must be on both sides are added with
`CURSEFORGE_FILES=274259:5141758,1023364:5766975` (Carry On and Armor Auto Swap, as numeric
project and file IDs, see below). With them, 163 mods load. Oculus, Automatic Tool Swap and
JJElytraSwap stay client-only; Forge accepts a client that has them.

### CraftTweaker scripts

The server's `scripts/` folder comes from the zip. All 42 `.zs` files are byte-identical
to the client instance's (SHA-256 compared). On start, `logs/crafttweaker.log` names all
42 files and ends with `Execution for loader 'crafttweaker' completed successfully`. The
owner reports that CurseForge **profile codes drop `scripts/`**, so friends must not get
their client that way (#8).

### Timings and memory

| | |
| --- | --- |
| First start (Forge install, unpack, Carry On, new world) | 57 s to `Done` |
| Start with the world already there | 34 s |
| `podman compose stop` | 8 s, exit code 0, log says `All dimensions are saved` |
| Java process size with `MEMORY=6G` and Aikar's flags, just after start | 7.14 GiB (about 1.1 GiB above the heap) |
| Container cap used | `mem_limit: 8g`, leaving about 1.4 GiB spare |

`podman compose down` removes the container and its log, so read the log (or check the
save line) before removing.

### Log

There are 120 ERROR and 914 WARN lines on startup. The ERRORs are recipe, tag and
advancement parse errors from mods, for example `prismcraft:prism_stripped_pale_oak_*`
recipes and the `createaddition:spools` tag. None of them stop the server. The voice chat
log says `Voice chat server started at port 24454`.

## Route B: `AUTO_CURSEFORGE` (not workable with this key)

- `CF_SLUG` + `CF_FILE_ID`: the image resolves the slug through CurseForge search, which
  returns 403.
- `CF_MODPACK_ZIP` (the client zip, downloaded by ID): the image still requires a slug
  ("A modpack page URL or slug identifier is required even with a provided modpack zip").
  It then makes the same search call and fails with "Access to https://api.curseforge.com
  is forbidden or rate-limit has been exceeded".

## The API key

- It is kept in `.env`, single-quoted. podman-compose 1.6.0 passes it through intact: it
  has the same SHA-256 inside the container as on the host.
- Every `GET /v1/mods/search` returns **403**, whatever the parameters. Everything that
  works by ID returns 200: `GET /v1/mods/{id}`, `GET /v1/mods/{id}/files/{fileId}`,
  `…/download-url`, `POST /v1/mods` and `POST /v1/mods/files`. Why search is blocked is
  unknown; it may be a restriction on this key.
- **Rule:** always refer to CurseForge projects and files by numeric ID, never by slug.
  `CURSEFORGE_FILES=carry-on:5141758` fails, while `274259:5141758` works.

## What this changes in other issues

- **#3:** take the server-files file ID from `alternateFileId`, and each added mod's
  project and file IDs from `installedAddons`. Never use slugs.
- **#4:** generate Route A:
  - `TYPE=FORGE` with `VERSION` and `FORGE_VERSION` taken from the instance
  - `GENERIC_PACK` pointing at the server-files zip, downloaded by ID and checked against
    CurseForge's SHA-1
  - `CURSEFORGE_FILES` with numeric IDs
  - `ALLOW_FLIGHT=TRUE`
  - `LEVEL_TYPE=the_vault:sky_vaults` (Sky Vaults, decided and verified 2026-12-21;
    normal stays selectable)
  - a container cap of heap + 2 GB
- **#5:** Stop is `compose stop` (the world saves in seconds). Read the log before `down`.
- **#7:** an update downloads the new server-files zip (the new client file's
  `alternateFileId`). The image re-applies a generic pack when its checksum changes.
- **#10:** the JVM used about 1.1 GiB beyond the heap at idle, and uses more with players
  and world generation. Use `MemAvailable − 3 GB` for the suggestion instead of
  `− 2 GB`, and cap the container at heap + 2 GB.
- **#11 (new):** package and smoke-test the launcher on Windows and macOS; a friend who
  is not on Linux hosts from there by running the app.

## Join test

**First try: refused, because of how `localhost` resolves.** "Direct Connection" to
`localhost` failed with `connect(..) failed: Address family not supported by protocol:
localhost/[0:0:0:0:0:0:0:1]:25565`. This PC resolves `localhost` to `::1` (IPv6) first,
and the game's connection is IPv4-only, so it never reached the server. The test server
also binds to `127.0.0.1` only. **Use `127.0.0.1`**, and give friends an IPv4 address or
a name that resolves to IPv4 (#8).

**Second try: refused, because of one mod.** Forge said "Connection closed - mismatched mod
channel list. The server is missing the following mods: Armor Auto Swap 1.18.2v2.0". It
listed only that mod, so Oculus, Automatic Tool Swap and JJElytraSwap are fine without a
server copy. Armor Auto Swap was added to the server by ID (`1023364:5766975`), and the
server restarted in 37 s.

**Third try: joined and played** (21:20 local time), from the unchanged CurseForge
instance at `127.0.0.1`.

| Check | Result | Evidence |
| --- | --- | --- |
| Join and play | Works | Owner played; the server log shows `SneakyHelix joined the game` |
| Voice chat over UDP 24454 | Works | The server log shows `Successfully authenticated player` and `successfully connected` |
| CraftTweaker scripts | Loaded | 42 of 42 files; `crafttweaker.log` ends `completed successfully` |
| Errors after joining | None | 0 ERROR or exception lines since the join |
| Opening a vault | Not tested | The owner couldn't test it in this session |
| Carry On in use | Not tested | It is loaded on both sides; the login passed Forge's mod check |

The client's own extras (Oculus, Automatic Tool Swap, JJElytraSwap) don't need a server
copy. Armor Auto Swap and Carry On do.

## Sky Vaults (the chosen world type)

Decided 2026-12-21: the real server uses the pack's Sky Vaults world type. Verified the
same evening with a throwaway container: the Route A setup with a fresh `data/` and
`LEVEL_TYPE: the_vault:sky_vaults`.

| Check | Result | Evidence |
| --- | --- | --- |
| Server boots | Works | ~60 s to `Done` (fresh world, 163 mods) |
| World type applied | Works | `server.properties` has `level-type=the_vault\:sky_vaults`; the new world's `level.dat` records generator `the_vault:sky_vaults` |
| CraftTweaker scripts | Loaded | Same server-files zip as Route A |
| New errors | None | The same mod parse errors as the normal-world run (7 loot-table lines vs 14, the same first one); nothing stops the server |

The world type only matters when the world is first created; changing the setting later
does not convert an existing world (#4 warns about this).

## Cross-platform: a friend hosts by running the app

Decided 2026-12-21: the friend who hosts is not on Linux, so ServerCraft runs on Windows
and macOS as well. Nothing above depends on the host OS:

- The launcher is JavaFX; the server is a container. The app drives whatever runtime is
  present — Podman or Docker on Linux, Docker Desktop (WSL2) on Windows, Docker Desktop
  on macOS (#5 detects; #4 writes per-OS mount options, `:Z` only on Linux).
- The pack needs no host tooling: the server-files zip ships `vh-setup-unix.sh`,
  `vh-setup.bat` and `vh-setup-powershell.ps1`, and ServerCraft runs none of them — the
  container covers all of it.
- A machine with no CurseForge instance still gets the identical server: the pack is
  resolved from built-in numeric IDs (project `1503412`, pack file `10203019`, server
  files `10203038`, both-sides mods `274259:5141758` and `1023364:5766975`) with the
  user's own API key (#3). Reading an instance stays an owner-only extra.
- What does differ per OS: start-on-boot (#8: systemd, Task Scheduler, launchd), the
  installers and the Windows smoke test (#11), and the data directories (#2's
  `AppPathsService`).

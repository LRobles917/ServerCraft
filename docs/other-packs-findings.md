# Other packs (#38): NeoForge, a custom profile and Fabric in a container

Run on 2026-12-24 on the main Fedora machine with Podman 6.2.1 and
`itzg/minecraft-server:java21`. `docs/spike-findings.md` covers Vault Hunters.

## Result

All three start from a server-files zip mounted as `GENERIC_PACK`, the same route as Vault
Hunters. Only the type, the versions and the Java image change.

| | Ambient Odyssey 1.8.1 | Custom profile | Small Fabric set |
| --- | --- | --- | --- |
| Loader | NeoForge 21.1.268 | NeoForge 21.1.268 | Fabric 0.20.1 |
| Minecraft | 1.21.1 | 1.21.1 | 1.21.1 |
| Server files | The author's, 1.88 GB | Built from the instance, 573 MB | Three mods by hand |
| Mods on the server | 443 | 143 | 3 |
| Heap given | 6 GB | 5 GB | 2 GB |
| Container start to `Done`, new world | 132 s | 46 s | 19 s |
| Memory used by the container | 7.9 of 8 GiB | 6.4 of 7 GB | 2.7 of 4 GB |
| Clean stop, world saved | Yes, 20 s | Yes | Yes, 11 s |

**Not tested:** joining any of them from a client. Quilt 0.30.2 and Forge 36.2.42 on Minecraft
1.16.5 (Java 8) were started later, in #40.

## Settings for each loader

| Loader | `TYPE` | Version variable |
| --- | --- | --- |
| Forge | `FORGE` | `FORGE_VERSION` |
| NeoForge | `NEOFORGE` | `NEOFORGE_VERSION` |
| Fabric | `FABRIC` | `FABRIC_LOADER_VERSION` |
| Quilt (run in #40) | `QUILT` | `QUILT_LOADER_VERSION` |

## Memory: heap + 2 GB is too tight for a big pack

Ambient Odyssey's Java process used 7.8 GiB on a 6 GB heap, before anyone joined. That leaves
about 0.1 GiB under a cap of heap + 2 GB, and the container is killed if it goes over. Vault
Hunters uses about 1.1 GiB beyond its heap. Use heap + 3 GB for packs this size.

The author asks for 8 GB at least and recommends 10 GB.

## What CurseForge records

- **Loader:** `baseModLoader` has the same fields for every loader. `type` is 1 for Forge, 4 for
  Fabric and 6 for NeoForge. `forgeVersion` holds the plain version, for Fabric too
  (`0.20.1`), and `name` holds the full one (`fabric-0.20.1-1.21.1`). `manifest.json` writes it
  as `fabric-0.19.3`, without the Minecraft version. Fabric was read from CurseForge's loader
  list and a Fabric pack's manifest, not from an installed instance.
- **Server files:** Ambient Odyssey's client file has both `serverPackFileId` and
  `alternateFileId`. Vault Hunters has only `alternateFileId`. A pack without server files can
  leave `serverPackFileId` out completely.
- **Mods without a download link:** CurseForge gives none for a mod whose author turned off
  downloads by other apps. That was 8 of the custom profile's 169 add-ons, exactly the ones the
  instance marks `allowModDistribution: false`. The server image's `CURSEFORGE_FILES` downloads
  them anyway (checked in #41 with Armor Auto Swap and Essential Tweaks), so a server never needs
  a jar from the instance. Anything that asks CurseForge for the link itself does.
- **Many files at once:** `POST /v1/mods/files` returned all 169 in one call.

## What is in an author's server files

Ambient Odyssey's zip has `mods`, `config`, `kubejs`, the NeoForge installer, start scripts and a
`server.properties`. That last file holds the author's defaults: hard difficulty, PvP off, a
simulation distance of 5 and a longer tick limit. ServerCraft should start a new server from
these instead of its own defaults.

The pack's `user_jvm_args.txt` asks for a 10 GB heap. The image replaces it with `MEMORY`.

## Telling client-only mods apart

Two packs with official server files show what a pack author really leaves out. For Ambient
Odyssey that is 80 of 523 mods:

| Signal | Mods marked | Author leaves out too | Author ships anyway |
| --- | --- | --- | --- |
| The jar's own metadata | 36 | 36 | 0 |
| The server image's list | 35 | 34 | 1 |
| CurseForge's *Client* tag, without *Server* | 62 | 51 | 11 |
| Any of them | 81 | 69 | 12 |

- The jar is the best source, and the CurseForge tag the weakest.
- 11 mods the author leaves out have no signal at all, such as FastSuite and Simple Backups.
- Vault Hunters ships 16 of the 17 mods these signals mark, and its server runs fine. So a mark
  means "not needed", not "will crash".

**A wrong guess rarely matters.** The custom profile started on the first try with 17 mods left
out. With all 17 put back, only Sodium stopped the server. After removing Sodium and Iris, which
needs it, the other 15 loaded without harm.

**How a crash looks:**

- Sodium stops Java before Minecraft starts. There is no crash report, only the log.
- The top lines of the error name the mod: `sodium_service@0.8.13+mc1.21.1`.
- `Attempted to load class … for invalid dist DEDICATED_SERVER` is not a crash. It appears in
  servers that start normally, so it can't be used to detect one.

What this doesn't show: whether leaving a mod out stops a client from joining. Armor Auto Swap did
that in Vault Hunters, so the owner still has to be able to change any suggestion.

**What ServerCraft's suggestions do with this (#43),** compared with the authors' own choice:

| Pack | Same choice | Author ships, suggested to leave out | Author leaves out, suggested to ship |
| --- | --- | --- | --- |
| Ambient Odyssey 1.8.1 | 500 of 523 | 12 | 11 |
| Vault Hunters 4.0.3 | 146 of 162 | 16 | 0 |

**A missing library** ends the server with exit code 0 and no failure line, on NeoForge 1.21.1 and
Forge 1.18.2 alike. The log has `Mod ID: 'x', Requested by: 'y', … Actual version: '[MISSING]'`.

## What this changes in other issues

- **#40:** the loader table above. The memory cap becomes heap + 3 GB for big packs.
- **#41:** use `serverPackFileId`, then `alternateFileId`, and allow both to be missing. Start
  from the pack's own `server.properties`.
- **#43:** trust the jar first, then the image's list, then the CurseForge tag. Look for
  `name@version` in the error's top lines to name the mod that crashed.
- **Joining** from a real client is part of finishing #41 and #43.

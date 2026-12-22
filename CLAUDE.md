# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this project is

**ServerCraft**: a launcher that runs a dedicated, modded Minecraft server for
**Vault Hunters Third Edition Remastered** in a container, so friends can join over the
internet. It reads the owner's CurseForge instance, generates the container setup and
handles the server's lifecycle (init, up, down, status, logs, console, backup, restore,
update).

**Status (2026-12-21): planning only.** The work items are GitHub issues #1–#10 in
`LRobles917/ServerCraft` (private). Start with #1 (the spike); each issue lists what
blocks it. Replace this section with the real structure as code lands.

## Decisions so far

- **Launcher:** a Java CLI app plus a small `servercraft.sh` bootstrap that checks for
  Java and a container runtime, builds the app if needed and passes its arguments through.
  Gradle (Kotlin DSL, wrapper 9.8.0), Java 25 toolchain, JUnit 6 via the BOM, package
  `io.github.lrobles917.servercraft`, application name `servercraft`. Same setup as
  `~/Projects/gtaiv-happinessmp/app`.
- **Runtime (confirmed 2026-12-21):** Compose, run with Podman (`podman compose` →
  podman-compose 1.6.0). Docker also works with the same file. Kubernetes is an optional
  later target (#9), generated from the same settings model.
- **Server image:** `itzg/minecraft-server:java17`. CurseForge doesn't link a server pack
  to this release, but file `10203038` (`…-4.0.3-server-files.zip`, 297 MB, parent file
  `10203019`) is the pack team's official server files. #1 decides between that zip and
  `TYPE=AUTO_CURSEFORGE` (built from the client manifest, with known client-only mods left out).
- **Mod source:** CurseForge API key, stored only in `.env`.
- **Players:** friends over the internet, so the server is whitelisted, in online mode,
  and never publishes RCON. See #8.
- **Memory (#10):** a value the owner sees and can change before every launch. By default
  it is suggested from free RAM: `MemAvailable` minus 2 GB, rounded down and clamped to
  4–12 GB. If free RAM can't be read, it is 8 GB. Priority: `--memory` flag, then the
  `SERVERCRAFT_MEMORY` env var, then `server.memory` in the settings file (unless `auto`),
  then the suggestion.

## Source instance

`~/Games/Minecraft_Mods/Instances/Vault Hunters Third Edition - Remastered`

- Pack 4.0.3: CurseForge project `1503412`, file `10203019`. Forge `40.3.11`, Minecraft
  `1.18.2`, so the server needs Java 17 (the container provides it).
- `minecraftinstance.json` (installed mods, loader) and `manifest.json` (the pack's 162 mods)
  are the inputs. Five mods were added on top of the pack: Carry On (needed on the server
  too), Armor Auto Swap, Automatic Tool Swap and JJElytraSwap (client-side), and the Solas
  shaderpack (client-only).
- Simple Voice Chat is in the pack: the server needs **UDP 24454** as well as
  **TCP 25565**.
- Never write to the instance. ServerCraft only reads it.

## Host facts (the main Fedora machine)

- Podman 6.2.1 with podman-compose 1.6.0 (no Docker).
- SELinux is enforcing: bind mounts need the `:Z` label.
- Host Java is 25, which runs the launcher, not the server.
- 31 GiB RAM shared with the desktop (and the game client, if played on the same machine).

## Secrets and data

- `.env` holds `CF_API_KEY` and the RCON password. It is gitignored, written with mode
  600, and never overwritten once it exists. CurseForge keys contain `$`, so the key is
  written single-quoted (`CF_API_KEY='…'`), which Compose reads literally; #1 confirms
  podman-compose does too. Never print the key, and never put it in an issue, commit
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

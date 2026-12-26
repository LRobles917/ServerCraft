# Hosting the server

For the person who runs the server: how to install ServerCraft, start a server for your pack,
keep several servers, and update or remove the app. You don't need Java. Your friends follow
the other guide, `JOINING.md`.

Version 1.0.3 and older only host one Vault Hunters server, so the parts about other packs and
several servers need a newer version.

## What you need

- A 64-bit PC with Windows 10 or 11, or Linux. There is a Mac version (Apple Silicon
  only), but nobody has tried it on a real Mac yet.
- 16 GB of RAM or more, and about 10 GB of free disk space. Big packs
  [need more](#how-much-ram-and-disk-space).
- The pack, installed in the CurseForge app on this PC. Vault Hunters Third Edition
  Remastered is the exception: it is built in, so you don't need a copy.
- The installer for your computer:

| Your computer | File |
| --- | --- |
| Windows | `ServerCraft-…-windows-x64.msi` |
| Fedora and similar | `ServerCraft-…-linux-x86_64.rpm` |
| Ubuntu, Debian, Mint | `ServerCraft-…-linux-amd64.deb` |
| Mac with Apple Silicon | `ServerCraft-…-macos-arm64.dmg` |

## 1. Install Docker or Podman

The server runs inside a container, so it needs one of these first.

**Windows**

1. Install [Docker Desktop](https://docs.docker.com/desktop/setup/install/windows-install/)
   and keep **Use WSL 2** ticked. Restart if it asks.
2. Open Docker Desktop and wait until it says the engine is running.
3. In its **Settings → General**, tick **Start Docker Desktop when you sign in**.

If it complains about virtualization, turn on *Intel VT-x* or *AMD SVM* in your PC's BIOS.

**Mac:** install [Docker Desktop](https://docs.docker.com/desktop/setup/install/mac-install/)
and open it once.

**Linux:** `sudo dnf install podman podman-compose` on Fedora, or
[Docker Engine](https://docs.docker.com/engine/install/) on Ubuntu, Debian and Mint.

## 2. Install ServerCraft

The installers aren't signed (that costs money every year), so Windows and macOS warn you
the first time. Only continue with a file you got directly from the person you know.

**Windows:** open the `.msi`. If a blue **Windows protected your PC** box appears, choose
**More info → Run anyway**. It doesn't ask for an administrator. ServerCraft is then in the
Start menu and on the desktop. If Windows blocks it with no way to continue, Smart App
Control is on; tell the person who sent you the file.

**Linux:** double-click the file, or in a terminal, from the folder it is in:

```
sudo dnf install ./ServerCraft-*.rpm      # Fedora
sudo apt install ./ServerCraft-*.deb      # Ubuntu, Debian, Mint
```

**Mac:** open the `.dmg` and drag ServerCraft into Applications. Open it once; macOS
refuses. Then go to **System Settings → Privacy & Security**, scroll down and choose
**Open Anyway**.

## 3. Set it up

Open ServerCraft and fill in:

1. **API key:** choose **Get a key on the CurseForge console**, sign in, and copy your own
   key. It stays on your computer.
2. **Pack:** choose what the server runs. The list has the packs you installed with
   CurseForge on this PC, and Vault Hunters, which is built in. **Other folder…** finds a pack
   kept anywhere else. If you added mods to a pack, saving shows the ones it doesn't know,
   with a suggestion for each.
3. **Whitelist:** the exact Minecraft names of everyone who may join, you included.
4. **Operators:** who may run commands in the game.
5. **Play over the internet:** needed when friends aren't on your network. The steps are at
   the end of `JOINING.md`, under *For the host*.

Then choose **Save and continue**.

The server keeps the pack version you chose, even when CurseForge updates your own copy. If you
add or remove mods there later, the server screen says so, and **Update the server** puts them
in place at the next start.

### Your own mix of mods

A profile you put together yourself, or a pack whose author publishes no server files, works
too: ServerCraft builds the server files from your copy. Saving then shows every mod with a
suggestion.

- **On the server:** anything that adds blocks, items, mobs or rules, and the libraries those
  need. When in doubt, leave it on the server; it rarely hurts.
- **Only in your game:** shaders, minimaps, sounds and other mods that only change what you see.
- The mods marked ⚠ come first, because ServerCraft is least sure about them.

If a mod stops the server from starting, ServerCraft names it and offers to leave it out and
start again. If it left out a library that another mod needs, it offers to put that back.

When you change the profile later, the server screen offers **Rebuild…**, also under
**Switch server → All servers… → More**. Keep the box ticked that copies the server first:
new or removed mods can change a world for good.

Your friends need the same profile. In CurseForge, open the profile's **⋮** menu, choose
**Export Profile**, tick the mods and the `config`, `scripts` and `kubejs` folders it has, and
send them the file. Don't send a profile code; it leaves files out.

## 4. Start the server

Check the RAM amount, then press **Start**. **On Windows with 16 GB of RAM, choose 6 GB for
Vault Hunters and 5 GB for other packs, or less**, because Docker Desktop only gets half of
your PC's memory by default. ServerCraft suggests an amount that fits and warns about one that
doesn't, once Docker is running.

To give Docker more on a PC with more than 16 GB, create the file `%UserProfile%\.wslconfig`
with the lines below, quit Docker Desktop, run `wsl --shutdown`, then open Docker again.
12 GB is an example for a PC with 24 GB or more.

```
[wsl2]
memory=12GB
```

The first start downloads the pack's server files (300 MB for Vault Hunters, almost 2 GB for a
very big pack) and the server itself, so give it several minutes. The log shows how far
unpacking the files is. When the log shows a line with `Done`, the server is ready.
Press **Stop** before you shut the computer down, so the world is saved.

**Copy for friends** copies a message with the pack, its version, the mods to add and the
address, ready to paste in your chat.

To have the server come back by itself, tick **Start when I log in** (on Linux, **Start
when this PC boots**).

## 5. Host more than one server

ServerCraft can keep several servers, each with its own world, pack, players and RAM. One
runs at a time, and all of them use the same address, so your friends never change it.

- **Add one:** **Switch server → Add a server…**, choose its pack, then **Add the server**.
  The key, the tunnel and the ports are this PC's, so you don't enter them again.
- **Swap:** choose it under **Switch server**. If one is running, ServerCraft says who is
  online and asks first, then stops it, saves its world and starts the other. Until the new
  one runs, **Switch back** returns to the one before. Friends need the other server's pack:
  send them **Copy for friends** again.
- **Rename, copy or delete one:** **Switch server → All servers…**, then **More**. A copy can
  include the world, which is a good way to try something risky. Deleting a server deletes
  its world for good, and only works while another server is the active one.

**Settings…** has two parts: **This server** for its name, pack and players, and **This PC**
for what all servers share.

### How much RAM and disk space

**RAM:** only the running server uses any, so what counts is your biggest pack, not how many
servers you keep. ServerCraft suggests an amount from what is free, and follows the pack author's
recommendation when there is one. The server uses 2 to 3 GB on top of the amount you choose, and
your own game needs its share too if you play on the same PC.

**Disk:** every server keeps its own copy of the pack. Measured with new worlds:

| Server | Server files | The server's folder |
| --- | --- | --- |
| Vault Hunters 4.0.3 | 0.3 GB | 0.6 GB |
| A NeoForge profile with 143 mods on the server | 0.6 GB | 0.7 GB |
| Ambient Odyssey 1.8.1, with 443 mods | 1.9 GB | expect 2 GB or more (not measured) |

Add about 1 GB for each Java version your packs need; servers with the same one share it. Worlds
grow as you explore, so leave room for that. **Switch server → All servers…** shows how much each
server takes now.

## Where your worlds are, and how to copy one

ServerCraft makes no backups yet. The quickest safety copy is inside the app: stop the server, then
**Switch server → All servers… → More → Duplicate…**, and include the world.

For a copy on another disk, stop the server first and copy its `world` folder:

| System | First server | Every other server |
| --- | --- | --- |
| Windows | `%APPDATA%\ServerCraft\data\world` | `%APPDATA%\ServerCraft\servers\<name>\data\world` |
| Linux | `~/.local/share/servercraft/data/world` | `~/.local/share/servercraft/servers/<name>/data/world` |
| Mac | `~/Library/Application Support/ServerCraft/data/world` | `~/Library/Application Support/ServerCraft/servers/<name>/data/world` |

`<name>` is the name the server had when you added it, in small letters with dashes. It stays the
same when you rename the server.

On Linux with Podman the files belong to the container, so a normal copy may be refused. This works:

```
podman unshare cp -r ~/.local/share/servercraft/data/world ~/world-copy
```

## Update or remove ServerCraft

- **Update:** stop the server, then open the newer installer. It replaces the old version
  and keeps your settings and world. On a Mac, drag the new one over the old one.
- **Remove:** untick **Start when I log in** and press **Stop** first. Then uninstall it
  like any other app, or with `sudo dnf remove servercraft` / `sudo apt remove servercraft`.
  Your world and settings stay on the computer:

| System | World and settings |
| --- | --- |
| Windows | `%APPDATA%\ServerCraft` |
| Linux | `~/.local/share/servercraft` and `~/.config/servercraft` |
| Mac | `~/Library/Application Support/ServerCraft` |

## Windows test checklist

ServerCraft hasn't been tried on a real Windows PC with Docker Desktop yet. If you are the
first, please note which of these work, and send a screenshot of anything that doesn't:

- [ ] The installer runs, and ServerCraft opens from the Start menu.
- [ ] With Docker Desktop closed, **Start** explains what is wrong.
- [ ] With Docker Desktop running, setup saves and **Start** works. The log ends with a line
      containing `Done`.
- [ ] You can join from the same PC, at the address `localhost`.
- [ ] A friend can join through the playit.gg address.
- [ ] **Stop** works, and the world is still there after the next **Start**.
- [ ] With **Start when I log in** ticked, the server is back after a restart and login.

If something fails, also send `%APPDATA%\ServerCraft\logs`. Never send the `.env` file or
`playit-secret-key`: they hold your keys.

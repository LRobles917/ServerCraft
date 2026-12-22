# Joining the server

For friends who play on a ServerCraft server: the Vault Hunters Third Edition Remastered
pack, run by a friend (the host) and reached over the internet through a playit.gg
tunnel. The first time takes about 15 minutes, most of it the pack download.

## What you need

- Minecraft Java Edition, on an account that owns it.
- The [CurseForge app](https://www.curseforge.com/download/app) (Windows, macOS or Linux).
- Your exact Minecraft name on the server's whitelist. Send it to the host first.
- The address the host sends you, a name like `something.tun.ply.gg`.

## 1. Install the pack, version 4.0.3

Open the pack's 4.0.3 file page and press **Install**. That opens the CurseForge app on
exactly this version:

<https://www.curseforge.com/minecraft/modpacks/vault-hunters-third-edition-remastered/files/10203019>

- Your version must match the server's exactly (4.0.3, Minecraft 1.18.2, Forge 40.3.11).
  If CurseForge offers an update later, wait until the host has updated the server.
- **Don't install from a profile code** someone shares. Profile codes leave out the
  pack's `scripts` folder (42 CraftTweaker recipe scripts), so your recipes would differ
  from the server's.

## 2. Add the two mods the server runs on top of the pack

The server has two mods that aren't in the pack. Forge refuses the login unless you have
both, at these exact versions:

| Mod | File to download | Page |
| --- | --- | --- |
| Carry On | `carryon-1.18.2-1.17.2.15.jar` | <https://www.curseforge.com/minecraft/mc-mods/carry-on/files/5141758> |
| Armor Auto Swap | `armor_auto_swap-1.18.2v2.0.jar` | <https://www.curseforge.com/minecraft/mc-mods/armor-auto-swap/files/5766975> |

1. Download both files from their pages (**Download**, not Install).
2. In the CurseForge app, open the pack's profile, open the **⋮** menu and choose
   **Open Folder**.
3. Drop both `.jar` files into the `mods` folder there.

Other client-only extras (shaders, tool or elytra swappers) are fine to keep. The server
doesn't need them.

## 3. Linux only: one Java setting

On Linux, add this to **CurseForge → Settings (gear) → Minecraft → Java Settings →
Additional Arguments**, after anything already there:

```
-Djava.net.preferIPv4Stack=true
```

Without it, the game tries to reach the tunnel over IPv6 and fails with
`connect(...) failed: Address family not supported by protocol`. As far as we know,
Windows and macOS don't need it.

## 4. Join

Launch the pack, then **Multiplayer → Add Server**, and type the address the host sent
you as the **Server Address**, exactly as sent (for example `something.tun.ply.gg`).

Always use the name, never an IP address. The tunnel uses the name to find the server,
so a bare IP is turned away.

## 5. Voice chat

The pack includes Simple Voice Chat, but its default key **V** is also used by four other
actions in this pack (a ping wheel, Easy Villagers, Mekanism and CoFH), so pressing it
opens the wrong menu. And on the host's copy, Push to Talk had no key at all. Fix both
once:

1. **Options → Controls → Key Binds**, then scroll to the **Voice Chat** section.
2. **Voice Chat Menu**: click it and press a free key, such as `'` (apostrophe) or **F6**.
3. **Push to Talk**: set a key, such as **Caps Lock** or a mouse side button.
4. Press your new menu key. Choose your microphone and test it. If it's muted, unmute it:
   **Mute Microphone** is on **M**.

On the host's copy, these keys were unused: `'`, `` ` ``, comma, minus, equals, F6–F10,
Insert, End, Delete, Caps Lock and mouse button 5. A key bound twice shows in red under
Key Binds.

## If something goes wrong

| What you see | What it means | What to do |
| --- | --- | --- |
| `You are not white-listed on this server!` | Your name isn't on the server's list | Send the host your exact Minecraft name. Once they add it in Settings, try again; no restart is needed. |
| `Connection closed - mismatched mod channel list`, naming a mod | A mod is missing or a different version | Check step 1 (version 4.0.3) and step 2 (both mods, at those exact files). |
| `connect(...) failed: Address family not supported by protocol` | A Linux game reaching for IPv6 | Step 3. |
| `Connection timed out`, or the server list says it can't connect | The server or its tunnel isn't running, or an IP was typed | Check you typed the name. Ask the host whether the server screen shows **✓ playit.gg tunnel running**. |
| Voice chat shows as not connected | The voice tunnel can't be reached | Ask the host to press Stop, then Start. The voice address is refreshed at every Start. |

## For the host

Before friends join:

- Add their exact names in **Settings → Whitelist**. While the server runs, the list is
  applied as soon as you leave Settings. Anyone not on it is removed at the next sync.
- Send them this guide and the address from the server screen (**Friends join at**, with
  **Copy**).
- Keep the server running while they play. The server screen shows
  **✓ playit.gg tunnel running** when the tunnel is up; if it says it isn't, press Stop,
  then Start.
- To have it come back after a restart, tick **Start when this PC boots** beside the
  Start button. The server and tunnel then start at boot, before anyone logs in, and the
  whitelist is synced once the console answers. Stop still stops it; the box only decides
  whether it comes back on its own. On Linux the output is in
  `journalctl --user -u servercraft`. On Windows and macOS the box reads
  **Start when I log in**, and it starts at login instead.

Setting up playit.gg, once per host:

1. Create a free account on [playit.gg](https://playit.gg).
2. Add an agent for Docker and copy its secret key. The **Get a key on playit.gg** link in
   Setup opens the agents page. Paste the key into **Setup → Play over the internet →
   playit.gg secret key**. ServerCraft keeps it in its own private file and never shows it
   again.
3. Create two tunnels on that agent, each with the local address `127.0.0.1`:
   - **Minecraft Java**, local port **25565**. Its address goes into **Address friends
     type**.
   - **MC: Simple Voice Chat** (UDP), local port **24454**. Its address, with its port,
     goes into **Voice chat tunnel**, for example `name.tun.ply.gg:49253`.
4. Save, then Start. The log shows `Voice chat goes through …` and `Friends join at …`.

The local ports are the server's own ports inside its container, so they stay 25565 and
24454 even if you change the ports ServerCraft opens on your machine. playit.gg's free
plan covered both tunnels when this was set up (December 2026). Hosting has only been
tested on Linux so far; Windows and macOS hosting arrives with #11.

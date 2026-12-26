# Joining the server

For friends who play on a ServerCraft server: a modded Minecraft server run by a friend (the
host) and reached over the internet. Most of the time goes into downloading the pack.

**Is the server Vault Hunters?** Do these steps, and also
[the extra ones for Vault Hunters](#vault-hunters-the-extra-steps).

## What you need

- Minecraft Java Edition, on an account that owns it.
- The [CurseForge app](https://www.curseforge.com/download/app) (Windows, macOS or Linux).
- Your exact Minecraft name on the server's whitelist. Send it to the host first.
- The host's message, which ServerCraft writes for them (**Copy for friends**). It has the
  pack, its version, any mods to add and the address, a name like `something.tun.ply.gg`.

## 1. Install the pack, in the server's version

**A pack from CurseForge:** open the link in the message, choose **Files**, find the version
the message names and press **Install** there. That opens the CurseForge app on exactly that
version.

**A profile the host put together:** the host sends you a file. In the CurseForge app choose
**Create Custom Profile**, then import, and pick that file.

- Your version must match the server's exactly. If CurseForge offers an update later, wait
  until the host says the server has moved too.
- **Don't install from a profile code** someone shares. A code can leave out files the server
  has, such as recipe scripts, so your game would differ from the server's.

## 2. Add the mods the message lists

Skip this if the message lists none. Otherwise the server has mods that aren't in the pack, and
it can turn you away without them.

1. Open each mod's link, choose **Files**, and download the file the message names
   (**Download**, not Install). The number in the message is the last part of that file's
   web address.
2. In the CurseForge app, open the pack's profile, open the **⋮** menu and choose
   **Open Folder**.
3. Drop the `.jar` files into the `mods` folder there.

Extras that only change your own game, such as shaders or a minimap, are usually fine to keep.

## 3. Join

Launch the pack, then **Multiplayer → Add Server**, and type the address the host sent
you as the **Server Address**, exactly as sent.

Always use the name, never an IP address. The tunnel uses the name to find the server,
so a bare IP is turned away.

## 4. Voice chat, if the pack has it

Some packs include Simple Voice Chat. Set it up once:

1. **Options → Controls → Key Binds**, then scroll to the **Voice Chat** section. A key that
   shows in red is used twice; click it and press a free one.
2. Give **Push to Talk** a key if it has none, or it can't be used.
3. In the game, press the **Voice Chat Menu** key. Choose your microphone and test it.

## If something goes wrong

| What you see | What it means | What to do |
| --- | --- | --- |
| `You are not white-listed on this server!` | Your name isn't on the server's list | Send the host your exact Minecraft name. Once they add it in Settings, try again; no restart is needed. |
| A message about missing or mismatched mods or channels, such as `Connection closed - mismatched mod channel list` | A mod is missing or a different version | Check step 1 (the exact version) and step 2 (every mod in the message, at that exact file). |
| `connect(...) failed: Address family not supported by protocol` | A Linux game reaching for IPv6 | Add [the Java setting for Linux](#linux-one-java-setting). |
| `Connection timed out`, or the server list says it can't connect | The server or its tunnel isn't running, or an IP was typed | Check you typed the name. Ask the host whether the server screen shows **✓ playit.gg tunnel running**. |
| It worked before, and now the mods don't match | The host may have switched to another server, at the same address | Ask for the new message, and launch that pack. |
| Voice chat shows as not connected | The voice tunnel can't be reached | Ask the host to press Stop, then Start. The voice address is refreshed at every Start. |

### Linux: one Java setting

Add this to **CurseForge → Settings (gear) → Minecraft → Java Settings → Additional
Arguments**, after anything already there:

```
-Djava.net.preferIPv4Stack=true
```

Without it, some packs try to reach the tunnel over IPv6 and fail. Vault Hunters needs it on
Linux. As far as we know, Windows and macOS don't.

## Vault Hunters: the extra steps

For Vault Hunters Third Edition Remastered **4.0.3** (Minecraft 1.18.2, Forge 40.3.11).

**The pack:** install it from its 4.0.3 file page:
<https://www.curseforge.com/minecraft/modpacks/vault-hunters-third-edition-remastered/files/10203019>

A profile code leaves out this pack's `scripts` folder (42 recipe scripts), so never use one
here.

**Two mods to add:** Forge refuses the login unless you have both, at these exact versions.

| Mod | File to download | Page |
| --- | --- | --- |
| Carry On | `carryon-1.18.2-1.17.2.15.jar` | <https://www.curseforge.com/minecraft/mc-mods/carry-on/files/5141758> |
| Armor Auto Swap | `armor_auto_swap-1.18.2v2.0.jar` | <https://www.curseforge.com/minecraft/mc-mods/armor-auto-swap/files/5766975> |

**On Linux:** add [the Java setting](#linux-one-java-setting) before you join.

**Voice chat keys:** the default menu key **V** is also used by four other actions in this pack
(a ping wheel, Easy Villagers, Mekanism and CoFH), so it opens the wrong menu. And on the host's
copy, Push to Talk had no key at all. Under **Key Binds → Voice Chat**:

- Set **Voice Chat Menu** to a free key, such as `'` (apostrophe) or **F6**.
- Set **Push to Talk**, for example to **Caps Lock** or a mouse side button.
- If your microphone is muted, **Mute Microphone** is on **M**.

On the host's copy, these keys were unused: `'`, `` ` ``, comma, minus, equals, F6–F10,
Insert, End, Delete, Caps Lock and mouse button 5.

## For the host

Before friends join:

- Add their exact names in **Settings → Whitelist**. While the server runs, the list is
  applied as soon as you leave Settings. Anyone not on it is removed at the next sync.
- Send them this guide and the message from **Copy for friends** on the server screen. If
  you put the pack together yourself, also send its exported file; the hosting guide shows how.
- After you switch to another server, send the new message. The address stays the same, but
  the pack doesn't.
- Keep the server running while they play. The server screen shows
  **✓ playit.gg tunnel running** when the tunnel is up; if it says it isn't, press Stop,
  then Start.
- To have it come back after a restart, tick **Start when this PC boots** beside the
  Start button. The server and tunnel then start at boot, before anyone logs in, and the
  whitelist is synced once the console answers. Stop still stops it; the box only decides
  whether it comes back on its own. On Linux the output is in
  `journalctl --user -u servercraft`. On Windows and macOS the box reads
  **Start when I log in**, and it starts at login instead.

Setting up playit.gg, once per host. All your servers share it:

1. Create a free account on [playit.gg](https://playit.gg).
2. Add an agent for Docker and copy its secret key. The **Get a key on playit.gg** link in
   Setup opens the agents page. Paste the key into **Setup → Play over the internet →
   playit.gg secret key**. ServerCraft keeps it in its own private file and never shows it
   again.
3. Create two tunnels on that agent, each with the local address `127.0.0.1`:
   - **Minecraft Java**, local port **25565**. Its address goes into **Address friends
     type**.
   - **MC: Simple Voice Chat** (UDP), local port **24454**, for packs that have it. Its address, with its port,
     goes into **Voice chat tunnel**, for example `name.tun.ply.gg:49253`.
4. Save, then Start. The log shows `Voice chat goes through …` and `Friends join at …`.

The local ports are the server's own ports inside its container, so they stay 25565 and
24454 even if you change the ports ServerCraft opens on your machine. playit.gg's free
plan covered both tunnels when this was set up (December 2026). Hosting has only been
tested on Linux so far; Windows and macOS hosting arrives with #11.

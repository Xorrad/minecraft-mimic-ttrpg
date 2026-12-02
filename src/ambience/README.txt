AMBIANCE AREAS
==============

Areas of the world where players hear sounds: a loop (e.g. 1 minute of tavern noise, played again and
again) or a playlist (a few songs played in random order). The sound fades out just outside the area.

SOUNDS
  Put Ogg Vorbis files (.ogg) in sounds/, in folders if you like. Each one's id is its path in lowercase,
  without ".ogg": sounds/Tavern/Crowd Noise.ogg is "tavern/crowd_noise".
  The plugin builds a resource pack of them (pack.zip here, for reference) and serves it itself: players
  get it when they join. New or changed sounds are picked up within a few seconds and sent to everyone
  online (ambience.auto-reload in config.yml), or with /ambience reload.
  The pack is served on the game's own port, and each player downloads it from the address they joined
  with: nothing else to open. To give another address, set ambience.pack-host in config.yml ("address" or
  "address:port").
  Through playit: its free Minecraft tunnels only carry the game, not the pack's download. Use a free web
  tunnel for the pack, started by the plugin: install cloudflared (Windows: winget install
  Cloudflare.cloudflared), then in config.yml set
    ambience.pack-tunnel: "cloudflared tunnel --url http://localhost:{port}"
  The plugin starts it with the server, reads its address (https://....trycloudflare.com, a new one each
  time) and gives it to players; nothing to open, no account. Other tunnel programs that print an address
  work too (localhost.run, ngrok...).
  (ambience.pack-share-port false serves the pack on ambience.pack-port, 8164 by default, instead of the
  game's port.)
  Make them mono: a sound fades out just outside its area and comes from its direction, but the game only
  does this for mono sounds. Stereo ones play at full volume up to the fade distance, then stop (the menus
  mark them). The fade distance is ambience.fade-distance (12 blocks by default) for areas up to 16 blocks
  wide, up to 3 times as far for larger ones; the sound lowers evenly to the ear, down to faint at the end
  (at 12: about half as loud 3 blocks away, a fifth at 6, faint at 9). Enclosed areas (a room,
  a cave) carry less far through their walls: down to a quarter of that for one closed all around; through
  an open door or a window, they carry as far as open air. Outside, walls
  and closed doors (almost as much as walls) between the player and the area muffle it; it takes the best way out, so it's heard
  through an open door or a window nearby, and comes from there. It's a little quieter behind the player.
  Audacity: Tracks > Mix > Mix Stereo Down to Mono, then File > Export Audio as Ogg.

AREAS
  An area is made of boxes, like WorldEdit selections, added or cut out in order. With the wand
  (/ambience wand):
    left-click a block         the first corner of a box
    right-click a block        its second corner: with an area selected, the box is added to it at once
                               (sneak to cut it out instead: a hole in the boxes before it)
    shift+left-click           select the area you aim at or stand in (again: the next one there; outside
                               every area: none)
    F (swap hands)             the selected area's menu; with none selected, a new area: type its name
                               (it starts from the two corners if you clicked them, else empty)
  /ambience create <name> [loop|playlist] makes a new area too. A new area is selected for the wand.
  Holding the wand shows the selected area (green boxes added, red ones cut out), the other areas nearby
  (light blue, purple), the next box from the first corner to the block you aim at (yellow, orange when
  cutting) and, in the action bar, the selected area.
  Commands:
    /ambience select [name]                  select an area for the wand (none if no name)
    /ambience add <name>, subtract <name>    the same as the wand, from your two corners, by name
    /ambience show <name>                    show its boxes for 30 seconds
    /ambience edit [name]                    the menu of an area (the one you're in if no name)
    /ambience list                           all the areas
    /ambience delete <name>, /ambience reload
  In an area's menu: its type (loop or playlist), volume, the volume slider of the players' options it
  follows (ambient, music...), its priority (where areas overlap, the highest plays) and its sounds:
  click "Choose the sound" (a loop) or "Add a song" (a playlist), then a sound (right-click to listen).
  Areas are kept in areas.yml.

PLAYERS
  /sounds (or /ambience sounds): turn all ambiance off, or some tracks only.
  Making areas needs the permission mimic.ambience.admin (operators).

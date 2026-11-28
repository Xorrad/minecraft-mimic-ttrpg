SKINS OF NPCs
=============

When an NPC is created with /char new, or when the head of the NPC menu is right-clicked,
the NPC gets a skin in one of these two ways:

1. PUT TOGETHER FROM PARTS (if there are parts for every required layer, see layers.yml)
   One random part is picked for each layer of layers.yml and they are stacked, first layer at the bottom.

   A part is a whole 64x64 Minecraft skin image (.png), transparent everywhere except where the part is.
   With the default layers there are two parts:
     body     the person: face, hair and beard, and a whole body in their skin colour
     clothes  the whole outfit, helmets, hats and hoods included, with the bare skin left transparent
              so the body shows through
   So an NPC gets the face of one skin and the clothes of another: the skin showing between its
   clothes always matches its face, and its helmet always matches its armour.

   Parts of a culture:
     cultures/<culture>/body/<gender>/<number>.png
     cultures/<culture>/clothes/<category>/<gender>/<number>.png
   Whole skins of a culture (the originals the parts were cut from), also picked for NPCs:
     cultures/<culture>/full/<category>/<gender>/<number>.png
   A full skin is picked instead of a put-together one as often as any single outfit: with F full skins
   and C clothes for the NPC's culture, category and gender, F / (F + C) of the time.
   Parts shared by every culture, used by a culture that has none of its own for a layer:
     parts/<layer>/[<category>/]<gender>/
   Female skins use the slim arm model and male skins the classic one, unless changed in layers.yml.
   Each put-together skin is saved in generated/, so you can check how it looks.

   SKIN IDS
   The 7-digit number in a file's name (e.g. 0000042.png) is its skin's id, unique among all cultures:
   a skin's body, clothes and full skin share it. /npcs skin <id> gives the selected NPCs a skin by id:
     0000042b   body 42, with random clothes of the NPC's culture (or of the body's culture)
     0000042c   clothes 42, on a random body of the NPC's culture (or of the clothes' culture)
     0000042f   the full skin 42
     0000042    the full skin 42 if there is one, else body 42 with clothes 42
   Leading zeros can be left out (42c).

   ANOTHER SKINS FOLDER
   With skins-folder set in config.yml (e.g. the plugin's src/skins/), skins are read from that folder
   instead of this one, as it is: nothing is copied into it. cache.yml and generated/ stay here.

   NEW SKINS WHILE THE SERVER RUNS
   Skins are read from these folders each time one is picked, so new files are used at once.
   With skins-sync-folder set in config.yml (e.g. the plugin's src/skins/ folder), the parts of that
   folder's cultures/ are copied here every few seconds: new and changed ones, and those removed there
   are removed here (synced.yml keeps track of them).

   PARTS THAT COME WITH THE PLUGIN
   The plugin comes with parts in cultures/: they're copied here once for each new version of the
   plugin. Parts you changed, and parts you added, are never replaced or removed; parts the plugin
   copied before and that you didn't change are updated (or removed if the new version hasn't them).
   bundled.yml keeps track of what was copied: delete it to have every part copied again.

   SHARING CLOTHES AND BODIES BETWEEN CULTURES (cultures.yml)
   The folders of cultures/ don't have to be named after a culture:
     skin   the folders a culture's clothes (and other layers) come from, one folder or a list
     body   the folders its bodies come from, so cultures of the same skin colour share faces
            (without it, the same folders as "skin")
   For example:
       FRENCH:
         name: French
         skin: medieval                 # clothes of cultures/medieval/
         body: [medieval, roman]        # bodies of cultures/medieval/ and cultures/roman/
       ENGLISH:
         name: English
         skin: [medieval, peasant]      # cultures/medieval/ and cultures/peasant/ together
   Without "skin", a culture uses its own folder, cultures/<culture id in lowercase>/.
   /culture info shows a culture's folders.

   CATEGORIES (citizen, soldier, noble, businessman, clergy...)
   Clothes are sorted by what the NPC is: cultures/<culture>/clothes/<category>/<gender>/.
   The category is chosen when creating an NPC (/char new <culture> <gender> <category>, citizen if left
   out) or when giving it a skin from its menu (right-click its head, then pick a category). Only the
   categories that have parts for the NPC's culture and gender are offered.
   For a category, a layer uses the culture's parts of that category, else the shared ones of that
   category, else the parts outside any category. So bodies, outside any category, go with every one.
   The default category and each category's name and icon in menus are in layers.yml; folder names are
   in lowercase.

   When a part covers the base layer, it hides the outer layer of the parts under it: a helmet or a
   headscarf hides the hair drawn on the outer layer of the head, so long hair never sticks out of it.

   MAKING PARTS (in the plugin's source)
   The parts are made from whole skins with tools/skin_manager.py, which shows them all, adds them (also
   from NameMC), sorts them and runs the two tools:
     tools/SkinPartsGenerator.java  cuts each source skin into a body and clothes: it finds the bare skin
                                    by the colour of the face, and tells headwear from hair by the colours
                                    the head shares with the outfit
     tools/SkinPartsPainter.java    paints new bodies (every skin tone, many hairstyles, beards) and
                                    everyday clothes of the cultures medieval, modern, arab, roman, japan, dwarf
   In the plugin's source, src/skins/cultures/ holds them all: the full skins (the originals, numbered,
   cut by the generator into the body and clothes of the same number) and the painted parts (numbers
   with no full skin). Settings (how each skin's head is split) are in skins.json and tags in tags.json,
   next to cultures/ (and bundled with it). Previews are in src/skins/previews/.

2. A WHOLE SKIN (if no skin could be put together)
   A random image from male/ or female/, depending on the NPC's gender: from its category's subfolder
   (e.g. male/soldier/) if there is one with images, else directly from male/ or female/.
   A file with "slim" in its name (e.g. anna_slim.png) uses the slim arm model.

Skins are uploaded to MineSkin (through Citizens) to be signed, which can take a few seconds.
Each image is only uploaded once: the result is kept in cache.yml, which is safe to delete.

#!/usr/bin/env python3
"""
Skin manager: browse, add, sort and remove the skins the plugin bundles, and run
tools/SkinPartsGenerator.java and tools/SkinPartsPainter.java, from one window.

Everything is in the project's src/skins/ folder:
    cultures/<culture>/full/<category>/<gender>/<number>.png     whole skins (the originals); the number is
                                                                the skin's id, unique among all cultures
    cultures/<culture>/body/<gender>/<number>.png                parts: those of the full skins are made by
    cultures/<culture>/clothes/<category>/<gender>/<number>.png  the generator (same number); the others are
                                                                painted ones (or made by hand)
    _unsorted/                                                  added or downloaded skins not sorted yet
    _removed/                                                   removed skins (left out of everything)
    previews/                                                   previews of the generator and the painter
    skins.json                                                  settings: each skin's head split, the
                                                                cultures and categories added, the painter's
    tags.json                                                   each skin's tags
(the plugin bundles cultures/, skins.json and tags.json).
"Skins folder..." opens another skins folder (e.g. a server's plugins/MimicTTRPG/skins/); the last one opened
is remembered (in tools/.mimic_skin_manager.json), and so is the folder skins were last added from.

    python tools/skin_manager.py [skins folder]

It opens maximized, without a console window (add --console to keep it, e.g. to see errors).

  - Left: cultures, categories and genders, with how many skins each has (painted bodies are in the
    category "body"); also the skins not sorted yet and the skipped ones (not cut into parts).
  - Middle: the full skins and the painted parts, front view. A painted body is previewed wearing random
    clothes of its culture, painted clothes on a random body ("Another" for another one). Arrow keys move the selection (Shift+arrows
    extend it; Home, End, Page Up and Page Down jump). Ctrl+C copies the ids of the selected skins;
    right-click a skin to copy one of its ids. The ids also show (selectable) above the preview. Click to select, Ctrl+click and Shift+click for several, Ctrl+A for all.
  - Right: the selected skin from the front and the back, the body and clothes parts the generator made
    of it (once generated), and its culture, category, gender, head split and tags, saved as soon as a
    value is picked (or typed, then Enter). Edited skins that leave the folder shown are followed to
    their new folder if Ctrl is held; otherwise the next skin is selected. A new culture, category or gender moves the skin to that
    folder (and removes its parts until the next Generate parts); a skin keeps its number (its id: in the plugin, /npcs skin 0000042b, 0000042c or 0000042f gives an NPC its
    body, clothes or the whole skin).
    "+" adds a new culture or category, kept in skins.json until it has skins.
  - Tags (comma-separated, editable): "added" (Add skins), "downloaded" (NameMC) and "generated" (Paint
    skins) are given automatically. The checkboxes at the top show or hide skins by tag, several at a
    time; generated skins are hidden at first.
  - Add skins copies skins into the folder selected on the left (or into "Not sorted"); Remove moves
    them to _removed/, with the parts of full skins.
  - Search NameMC opens NameMC in its own window, with a download button on each skin: downloaded skins
    go to the folder selected on the left (or into "Not sorted").
  - Paint skins runs SkinPartsPainter and files its bodies and clothes among the parts, tagged
    "generated", replacing those painted before. Generate parts runs SkinPartsGenerator, which makes the
    parts of every full skin again. Their output shows in a window.

Needs Python 3 with tkinter, Pillow (pip install pillow), pywebview for NameMC (pip install pywebview)
and Java 17+ to run the tools.
"""

import base64
import io
import json
import os
import queue
import random
import re
import shutil
import subprocess
import sys
import threading
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, simpledialog, ttk

try:
    from PIL import Image, ImageTk
except ImportError:
    sys.exit("This app needs Pillow: pip install pillow")

PROJECT = Path(__file__).resolve().parent.parent
SKINS = Path("src") / "skins"
CULTURES, PREVIEWS = "cultures", "previews"
BODY, CLOTHES, FULL = "body", "clothes", "full"
UNSORTED, REMOVED, PAINTING = "_unsorted", "_removed", "_painting"
SETTINGS, TAGS = "skins.json", "tags.json"
BROWSER_STORAGE = ".namemc_browser"
# Remembers the skins folder opened last and where skins were added from: next to this tool (not shared:
# it's in .gitignore).
USER_SETTINGS = Path(__file__).resolve().parent / ".mimic_skin_manager.json"
GENDERS = ["male", "female"]
HEADS = ["auto", "body", "clothes", "body-only", "clothes-only", "skip"]
SKIP = "skip"
DEFAULT_CATEGORY = "citizen"
DEFAULT_CATEGORIES = ["citizen", "soldier", "noble", "businessman", "clergy"]
TAG_GENERATED, TAG_ADDED, TAG_DOWNLOADED = "generated", "added", "downloaded"
DEFAULT_TAGS = [TAG_ADDED, TAG_DOWNLOADED, TAG_GENERATED]
NO_TAG = "(no tag)"
KEEP = "<keep>"   # shown in a field when the selected skins have different values: it leaves them as they are
NAMEMC = "https://namemc.com"
# The cultures tools/SkinPartsPainter.java can paint.
PAINTED_CULTURES = ["medieval", "modern", "arab", "roman", "japan", "dwarf", "greek", "indian", "vikinn", "breizhat"]
ALL_CULTURES = "all cultures"
NAME_PATTERN = re.compile(r"^[a-z0-9_-]+$")   # cultures, categories and tags: folder-like names

THUMB_SCALE = 4
CELL_W, CELL_H = 16 * THUMB_SCALE + 20, 32 * THUMB_SCALE + 30
PREVIEW_SCALE = 5
PART_SCALE = 3
BACKGROUND = "#5a6e82"
SELECTED = "#ffd23c"


# ---- Paths ----

def sorted_parts(path):
    """(culture, category, gender, name) of a sorted skin, else None (not sorted yet). Paths are relative to
    src/skins/: cultures/<culture>/full|clothes/<category>/<gender>/<name>.png, or
    cultures/<culture>/body/<gender>/<name>.png, whose category is "body"."""
    parts = path.split("/")
    if not parts or parts[0] != CULTURES or any(p.startswith("_") for p in parts[1:-1]):
        return None
    if len(parts) == 6 and parts[2] in (FULL, CLOTHES):
        return parts[1], parts[3], parts[4], parts[5]
    if len(parts) == 5 and parts[2] == BODY:
        return parts[1], BODY, parts[3], parts[4]
    return None


def ids_of(path):
    """The plugin ids of a sorted skin, as (what, id): a full skin has three (its full skin, body and
    clothes), a part one. Empty for a skin not sorted yet."""
    sid, kind = skin_id(path), kind_of(path)
    if not sid:
        return []
    if kind == FULL:
        return [("full", sid + "f"), ("body", sid + "b"), ("clothes", sid + "c")]
    return [(kind, sid + kind[0])]


def kind_of(path):
    """full, body or clothes for a sorted skin, else None."""
    parts = path.split("/")
    return parts[2] if sorted_parts(path) else None


def make_path(culture, kind, category, gender, name):
    if kind == BODY:
        return "%s/%s/%s/%s/%s" % (CULTURES, culture, BODY, gender, name)
    return "%s/%s/%s/%s/%s/%s" % (CULTURES, culture, kind, category, gender, name)


ID_DIGITS = 7   # skin ids (and file names) are 7-digit numbers, e.g. 0000042


def number_name(number):
    return "%0*d.png" % (ID_DIGITS, number)


def skin_id(path):
    """The id of a sorted skin: its 7-digit number, unique among all skins (the plugin adds b, c or f for its
    body, clothes and full parts, e.g. 0000042c)."""
    parts = sorted_parts(path)
    stem = Path(parts[3]).stem if parts else ""
    return "%0*d" % (ID_DIGITS, int(stem)) if stem.isdigit() else None


# ---- Skin images ----

def load_skin(source):
    """The skin as a 64x64 RGBA image (old 64x32 skins padded), or None if it isn't a skin."""
    try:
        image = Image.open(source).convert("RGBA")
    except Exception:
        return None
    if image.size == (64, 32):
        padded = Image.new("RGBA", (64, 64))
        padded.paste(image, (0, 0))
        # Old skins have no left arm and leg: Minecraft mirrors the right ones.
        padded.paste(image.crop((0, 16, 16, 32)).transpose(Image.FLIP_LEFT_RIGHT), (16, 48))
        padded.paste(image.crop((40, 16, 56, 32)).transpose(Image.FLIP_LEFT_RIGHT), (32, 48))
        image = padded
    return image if image.size == (64, 64) else None


def is_slim(image):
    return all(image.getpixel((x, y))[3] == 0 for x in (54, 55) for y in range(20, 32))


def view(image, back=False):
    """A 16x32 view of the skin from the front or the back, outer layer over the base layer."""
    aw = 3 if is_slim(image) else 4
    if back:
        draws = [(24, 8, 8, 8, 4, 0), (56, 8, 8, 8, 4, 0), (32, 20, 8, 12, 4, 8), (32, 36, 8, 12, 4, 8),
                 (48 + aw, 20, aw, 12, 12, 8), (48 + aw, 36, aw, 12, 12, 8),
                 (40 + aw, 52, aw, 12, 4 - aw, 8), (56 + aw, 52, aw, 12, 4 - aw, 8),
                 (12, 20, 4, 12, 8, 20), (12, 36, 4, 12, 8, 20), (28, 52, 4, 12, 4, 20), (12, 52, 4, 12, 4, 20)]
    else:
        draws = [(8, 8, 8, 8, 4, 0), (40, 8, 8, 8, 4, 0), (20, 20, 8, 12, 4, 8), (20, 36, 8, 12, 4, 8),
                 (44, 20, aw, 12, 4 - aw, 8), (44, 36, aw, 12, 4 - aw, 8),
                 (36, 52, aw, 12, 12, 8), (52, 52, aw, 12, 12, 8),
                 (4, 20, 4, 12, 4, 20), (4, 36, 4, 12, 4, 20), (20, 52, 4, 12, 8, 20), (4, 52, 4, 12, 8, 20)]
    result = Image.new("RGBA", (16, 32))
    for u, v, w, h, x, y in draws:
        result.alpha_composite(image.crop((u, v, u + w, v + h)), (x, y))
    return result


def outer_of(x, y):
    """The pixel of the outer layer over a pixel of the base layer, or None."""
    if y < 16 and x < 32:
        return x + 32, y
    if 16 <= y < 32 and x < 56:
        return x, y + 16
    if y >= 48 and 16 <= x < 32:
        return x - 16, y
    if y >= 48 and 32 <= x < 48:
        return x + 16, y
    return None


def compose(body, clothes):
    """A body wearing clothes, put together as the plugin does: the clothes over the body, hiding the
    body's outer layer under them, then the body's outer layer over the torso, arms and legs (long hair,
    beards) over the clothes."""
    skin = body.copy()
    pixels, cloth = skin.load(), clothes.load()
    for y in range(64):
        for x in range(64):
            if cloth[x, y][3] and outer_of(x, y):
                pixels[outer_of(x, y)] = (0, 0, 0, 0)
    skin.alpha_composite(clothes)
    pixels, own = skin.load(), body.load()
    for ax, ay, w, h in ((16, 32, 24, 16), (40, 32, 16, 16), (48, 48, 16, 16), (0, 32, 16, 16), (0, 48, 16, 16)):
        for y in range(ay, ay + h):
            for x in range(ax, ax + w):
                if own[x, y][3]:
                    pixels[x, y] = own[x, y]
    return skin


def scaled(image, scale):
    return ImageTk.PhotoImage(image.resize((image.width * scale, image.height * scale), Image.NEAREST))


def find_java():
    home = os.environ.get("JAVA_HOME")
    if home:
        for exe in ("java.exe", "java"):
            if (Path(home) / "bin" / exe).exists():
                return str(Path(home) / "bin" / exe)
    found = shutil.which("java")
    if found:
        return found
    for base in (Path(r"C:\Program Files\Java"), Path(r"C:\Program Files\Eclipse Adoptium")):
        if base.exists():
            for jdk in sorted(base.iterdir(), reverse=True):
                if (jdk / "bin" / "java.exe").exists():
                    return str(jdk / "bin" / "java.exe")
    return None


def read_json(path):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {}


def write_json(path, data):
    path.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n", encoding="utf-8")


# ---- Library: the source skins, their settings and tags ----

class Library:
    """The skins of a skins folder (e.g. src/skins/), with its skins.json and tags.json. Paths are relative
    to the skins folder."""

    def __init__(self, skins):
        self.skins = skins
        self.root = skins
        self.settings = read_json(skins / SETTINGS)
        self.tags = read_json(skins / TAGS)

    def save_settings(self):
        write_json(self.skins / SETTINGS, self.settings)

    def save_tags(self):
        write_json(self.skins / TAGS, self.tags)

    def full_numbers(self):
        folder = self.root / CULTURES
        if not folder.is_dir():
            return set()
        return {p.stem for p in folder.glob("*/" + FULL + "/*/*/*.png")}

    def files(self):
        """The skins: full skins, parts that aren't made of a full skin (painted ones), and those not sorted."""
        result = []
        full = self.full_numbers()
        cultures = self.root / CULTURES
        if cultures.is_dir():
            for path in sorted(cultures.rglob("*.png")):
                rel = path.relative_to(self.root).as_posix()
                kind = kind_of(rel)
                if kind == FULL or (kind in (BODY, CLOTHES) and path.stem not in full):
                    result.append(rel)
        unsorted = self.root / UNSORTED
        if unsorted.is_dir():
            result += sorted(UNSORTED + "/" + p.name for p in unsorted.iterdir() if p.suffix.lower() == ".png")
        return result

    def all_parts(self, kind):
        """Every body or clothes part, those made from full skins included."""
        folder = self.root / CULTURES
        if not folder.is_dir():
            return []
        pattern = "*/%s/*/*.png" % kind if kind == BODY else "*/%s/*/*/*.png" % kind
        return [p.relative_to(self.root).as_posix() for p in sorted(folder.glob(pattern))]

    def head(self, path):
        return self.settings.get("heads", {}).get(path, "auto")

    def set_head(self, path, mode):
        heads = self.settings.setdefault("heads", {})
        if mode == "auto" or kind_of(path) in (BODY, CLOTHES):
            heads.pop(path, None)
        else:
            heads[path] = mode

    def tags_of(self, path):
        return self.tags.get(path, [])

    def set_tags(self, path, tags):
        if tags:
            self.tags[path] = sorted(set(tags))
        else:
            self.tags.pop(path, None)

    def used_numbers(self):
        """The numbers of every skin file: each one is a skin's id, unique among all cultures."""
        folder = self.root / CULTURES
        if not folder.is_dir():
            return set()
        return {int(p.stem) for p in folder.rglob("*.png") if p.stem.isdigit()}

    def removed_numbers(self):
        folder = self.root / REMOVED
        if not folder.is_dir():
            return set()
        return {int(p.stem) for p in folder.rglob("*.png") if p.stem.isdigit()}

    def next_number(self, taken=()):
        """A number no skin has ever had: above every skin's, removed ones included, and above the last one
        given ("last_number" in skins.json), so an id never comes to mean another skin (skins painted
        again get new numbers too). Saved with the settings."""
        used = self.used_numbers() | self.removed_numbers() | set(taken)
        number = max([self.settings.get("last_number", 0)] + list(used)) + 1
        self.settings["last_number"] = number
        return number

    def move(self, old, new):
        """Moves a skin, with its head split and tags."""
        target = self.root / new
        target.parent.mkdir(parents=True, exist_ok=True)
        (self.root / old).rename(target)
        heads = self.settings.setdefault("heads", {})
        if old in heads:
            heads[new] = heads.pop(old)
        if old in self.tags:
            self.tags[new] = self.tags.pop(old)
        self.prune(self.root / old)

    def remove_parts_of(self, number):
        """Removes the parts the generator made of a full skin (they're made again by Generate parts)."""
        for kind in (BODY, CLOTHES):
            for path in (self.root / CULTURES).glob("*/%s/**/%s.png" % (kind, number)):
                path.unlink()
                self.prune(path)

    def sort_into(self, path, culture, category, gender):
        """Moves a skin to that culture, category and gender, keeping its number (its id) if it has one, else
        taking the next free number. A painted body stays a body (category "body"), and a full skin or
        clothes can't become one. Returns its new path."""
        kind = kind_of(path) or FULL
        parts = sorted_parts(path)
        if kind != BODY and category == BODY:
            category = parts[1] if parts else DEFAULT_CATEGORY
        if parts and Path(parts[3]).stem.isdigit():
            name = parts[3]
        else:
            name = number_name(self.next_number())
        new = make_path(culture, kind, category, gender, name)
        if new != path:
            self.move(path, new)
            if kind == FULL:
                self.remove_parts_of(Path(name).stem)
        return new

    def remove(self, path):
        source = self.root / path
        target = self.root / REMOVED / path
        n = 2
        while target.exists():
            target = target.with_name("%s_%d%s" % (Path(path).stem, n, target.suffix))
            n += 1
        target.parent.mkdir(parents=True, exist_ok=True)
        if source.exists():
            shutil.move(str(source), str(target))
        if kind_of(path) == FULL:
            self.remove_parts_of(Path(path).stem)
        self.settings.setdefault("heads", {}).pop(path, None)
        self.tags.pop(path, None)
        self.prune(source)

    def prune(self, file):
        """Removes the folders a skin leaves empty."""
        folder = file.parent
        while folder not in (self.root, self.root / CULTURES) and folder.is_dir() and not any(folder.iterdir()):
            folder.rmdir()
            folder = folder.parent

    def parts_of(self, path):
        """The body and clothes parts of a skin: those the generator made of a full skin, or the part itself."""
        parts = sorted_parts(path)
        if not parts:
            return None, None
        culture, category, gender, name = parts
        kind = kind_of(path)
        if kind == BODY:
            return self.root / path, None
        if kind == CLOTHES:
            return None, self.root / path
        cultures = self.root / CULTURES / culture
        return cultures / BODY / gender / name, cultures / CLOTHES / category / gender / name


# ---- App ----

class SkinManager(tk.Tk):

    def __init__(self, skins):
        super().__init__()
        self.library = Library(skins)
        self.title("Skin manager - " + str(skins))
        self.geometry("1380x860")
        self.minsize(900, 560)
        try:
            self.state("zoomed")              # Windows
        except tk.TclError:
            try:
                self.attributes("-zoomed", True)   # Linux
            except tk.TclError:
                pass

        self.files = []          # every skin, relative to src/skins/
        self.images = {}         # file -> 64x64 image
        self.thumbs = {}         # file -> PhotoImage
        self.visible = []        # files shown in the grid
        self.selection = []      # selected files, in the order shown
        self.anchor = None       # last clicked, for Shift+click
        self.filter_node = "all"
        self.photo_refs = []     # images of the details panel, kept alive
        self.dirty = False       # a field was typed in and not saved yet
        self.download_defaults = None   # culture, category, gender of skins downloaded from NameMC
        self.known_unsorted = set()
        self.tag_vars = {}       # which tags are shown: generated skins are hidden at first

        self.build()
        self.reload()
        self.known_unsorted = set(self.unsorted_files())
        self.after(2000, self.watch_unsorted)
        self.protocol("WM_DELETE_WINDOW", self.close)

    # ---- Layout ----

    def build(self):
        style = ttk.Style(self)
        if "vista" in style.theme_names():
            style.theme_use("vista")

        bar = ttk.Frame(self, padding=4)
        bar.pack(fill="x")
        ttk.Button(bar, text="Add skins...", command=self.add_skins).pack(side="left", padx=2)
        ttk.Button(bar, text="Remove", command=self.remove_selected).pack(side="left", padx=2)
        ttk.Button(bar, text="Search NameMC...", command=self.open_namemc).pack(side="left", padx=2)
        ttk.Separator(bar, orient="vertical").pack(side="left", fill="y", padx=6)
        ttk.Button(bar, text="Generate parts", command=self.generate).pack(side="left", padx=2)
        ttk.Button(bar, text="Paint skins...", command=self.paint).pack(side="left", padx=2)
        ttk.Button(bar, text="Open folder", command=lambda: os.startfile(self.library.skins)).pack(side="left", padx=2)
        ttk.Button(bar, text="Reload", command=self.reload).pack(side="left", padx=2)
        ttk.Button(bar, text="Skins folder...", command=self.choose_folder).pack(side="left", padx=2)
        self.search = tk.StringVar()
        self.search.trace_add("write", lambda *a: self.refresh_grid())
        ttk.Entry(bar, textvariable=self.search, width=28).pack(side="right", padx=2)
        ttk.Label(bar, text="Search").pack(side="right", padx=2)
        self.tag_bar = ttk.Frame(self, padding=(8, 0, 4, 4))
        self.tag_bar.pack(fill="x")

        panes = ttk.PanedWindow(self, orient="horizontal")
        panes.pack(fill="both", expand=True)

        # Cultures, categories, genders.
        left = ttk.Frame(panes)
        self.tree = ttk.Treeview(left, show="tree", selectmode="browse")
        tree_scroll = ttk.Scrollbar(left, orient="vertical", command=self.tree.yview)
        self.tree.configure(yscrollcommand=tree_scroll.set)
        self.tree.pack(side="left", fill="both", expand=True)
        tree_scroll.pack(side="right", fill="y")
        self.tree.bind("<<TreeviewSelect>>", self.on_tree_select)
        panes.add(left, weight=0)

        # Grid of skins.
        middle = ttk.Frame(panes)
        self.canvas = tk.Canvas(middle, background=BACKGROUND, highlightthickness=0)
        grid_scroll = ttk.Scrollbar(middle, orient="vertical", command=self.canvas.yview)
        self.canvas.configure(yscrollcommand=grid_scroll.set)
        self.canvas.pack(side="left", fill="both", expand=True)
        grid_scroll.pack(side="right", fill="y")
        self.canvas.bind("<Configure>", lambda e: self.layout_grid())
        self.canvas.bind("<Button-1>", self.on_click)
        self.canvas.bind("<Control-Button-1>", lambda e: self.on_click(e, toggle=True))
        self.canvas.bind("<Shift-Button-1>", lambda e: self.on_click(e, extend=True))
        self.canvas.bind("<Button-3>", self.on_right_click)
        # Ctrl+C on the grid copies the ids of the selected skins, one per line.
        self.canvas.bind("<Control-c>", lambda e: self.copy(self.main_ids(self.selection)))
        # Arrow keys move the selection (Shift: extend it), Home and End go to the first and last skin.
        for key, step in (("Left", (-1, 0)), ("Right", (1, 0)), ("Up", (0, -1)), ("Down", (0, 1))):
            self.canvas.bind("<%s>" % key, lambda e, step=step: self.move_selection(*step))
            self.canvas.bind("<Shift-%s>" % key, lambda e, step=step: self.move_selection(*step, extend=True))
        self.canvas.bind("<Home>", lambda e: self.move_selection(0, 0, to=0))
        self.canvas.bind("<End>", lambda e: self.move_selection(0, 0, to=-1))
        self.canvas.bind("<Prior>", lambda e: self.move_selection(0, -self.visible_rows()))
        self.canvas.bind("<Next>", lambda e: self.move_selection(0, self.visible_rows()))
        self.canvas.bind("<MouseWheel>", lambda e: self.canvas.yview_scroll(int(-e.delta / 120) * 3, "units"))
        self.canvas.bind("<Button-4>", lambda e: self.canvas.yview_scroll(-3, "units"))
        self.canvas.bind("<Button-5>", lambda e: self.canvas.yview_scroll(3, "units"))
        self.bind("<Control-a>", lambda e: self.select(list(self.visible)))
        self.bind("<Delete>", lambda e: self.remove_selected())
        # Whether Ctrl is held: an edit made with Ctrl held follows the edited skins to their new folder.
        self.ctrl_down = False
        for key in ("Control_L", "Control_R"):
            self.bind_all("<KeyPress-%s>" % key, lambda e: setattr(self, "ctrl_down", True), add="+")
            self.bind_all("<KeyRelease-%s>" % key, lambda e: setattr(self, "ctrl_down", False), add="+")
        self.bind("<FocusOut>", lambda e: setattr(self, "ctrl_down", False), add="+")
        panes.add(middle, weight=1)

        # Details of the selection.
        right = ttk.Frame(panes, padding=8, width=340)
        self.title_label = ttk.Label(right, text="", font=("Segoe UI", 10, "bold"), wraplength=320)
        self.title_label.pack(anchor="w")
        self.path_label = ttk.Label(right, text="", foreground="#555", wraplength=320)
        self.path_label.pack(anchor="w", pady=(0, 6))
        # The skin's ids, in a read-only field (to select them) and with buttons to copy them.
        id_row = ttk.Frame(right)
        id_row.pack(anchor="w", fill="x", pady=(0, 6))
        ttk.Label(id_row, text="Ids").pack(side="left", padx=(0, 6))
        self.ids_var = tk.StringVar()
        ttk.Entry(id_row, textvariable=self.ids_var, state="readonly", width=34, font=("Consolas", 9)).pack(side="left")
        self.copy_buttons = ttk.Frame(right)
        self.copy_buttons.pack(anchor="w", pady=(0, 6))
        self.preview = tk.Canvas(right, width=2 * 16 * PREVIEW_SCALE + 24, height=32 * PREVIEW_SCALE + 8,
                                 background=BACKGROUND, highlightthickness=0)
        self.preview.pack(anchor="w")
        # For a part: what it's shown with, and a button to show it with another one.
        self.partner_row = ttk.Frame(right)
        self.partner_label = ttk.Label(self.partner_row, text="", foreground="#555")
        self.partner_label.pack(side="left")
        self.partner_button = ttk.Button(self.partner_row, text="Another", command=self.another_partner)
        self.partner_button.pack(side="left", padx=(6, 0))
        self.partners = {}   # part -> the part it's shown with (clothes for a body, a body for clothes)
        ttk.Label(right, text="Parts made by the generator (body, clothes):").pack(anchor="w", pady=(8, 2))
        self.parts = tk.Canvas(right, width=2 * 16 * PART_SCALE + 24, height=32 * PART_SCALE + 8,
                               background=BACKGROUND, highlightthickness=0)
        self.parts.pack(anchor="w")

        form = ttk.Frame(right)
        form.pack(anchor="w", fill="x", pady=(10, 0))
        self.fields = {}
        for row, (name, label) in enumerate([("culture", "Culture"), ("category", "Category"), ("gender", "Gender"),
                                             ("head", "Head split"), ("tags", "Tags")]):
            ttk.Label(form, text=label).grid(row=row, column=0, sticky="w", pady=3)
            var = tk.StringVar()
            editable = name in ("culture", "category", "tags")
            if name == "tags":
                box = ttk.Entry(form, textvariable=var, width=24)
            else:
                box = ttk.Combobox(form, textvariable=var, width=22, state="normal" if editable else "readonly")
                # Saved as soon as a value is picked.
                box.bind("<<ComboboxSelected>>", lambda e: self.apply())
            box.grid(row=row, column=1, sticky="we", padx=(8, 0), pady=3)
            if editable:
                # Typed values are saved on Enter, when leaving the field, or when selecting other skins.
                box.bind("<KeyRelease>", self.on_type)
                box.bind("<Return>", lambda e: self.apply())
                box.bind("<FocusOut>", lambda e: self.dirty and self.apply())
            if name in ("culture", "category"):
                ttk.Button(form, text="+", width=3, command=lambda n=name: self.add_name(n)).grid(row=row, column=2, padx=(4, 0))
            self.fields[name] = (var, box)
        form.columnconfigure(1, weight=1)
        ttk.Label(right, text="Head split: auto finds headwear by itself; body keeps the whole head with\n"
                              "the body (hair taken for a hood); clothes gives the whole head to the clothes\n"
                              "(a helmet taken for hair); body-only and clothes-only keep the whole skin as\n"
                              "a body or as clothes (painted skins); skip leaves the skin out.\n"
                              "Tags: separated by commas.",
                  foreground="#555").pack(anchor="w", pady=(4, 8))

        buttons = ttk.Frame(right)
        buttons.pack(anchor="w")
        ttk.Button(buttons, text="Skip", command=self.skip).pack(side="left", padx=(0, 4))
        ttk.Button(buttons, text="Remove", command=self.remove_selected).pack(side="left", padx=4)
        ttk.Button(buttons, text="Show file", command=self.show_file).pack(side="left", padx=4)
        panes.add(right, weight=0)

        self.status = ttk.Label(self, text="", anchor="w", padding=(6, 2))
        self.status.pack(fill="x")

    # ---- Data ----

    def choose_folder(self):
        """Opens another skins folder (one with cultures/ in it, or an empty one to start)."""
        folder = filedialog.askdirectory(title="Skins folder (with cultures/ in it)", initialdir=str(self.library.skins),
                                         mustexist=True, parent=self)
        if not folder:
            return
        folder = Path(folder).resolve()
        if not (folder / CULTURES).is_dir():
            if (folder / SKINS / CULTURES).is_dir():
                folder = folder / SKINS          # the project folder was picked
            elif (folder / "skins" / CULTURES).is_dir():
                folder = folder / "skins"        # a plugin's data folder was picked
            elif not messagebox.askyesno("Skin manager", "%s has no cultures/ folder.\n\nUse it as a new, empty "
                                         "skins folder?" % folder, parent=self):
                return
        if self.dirty:
            self.apply()
        (folder / CULTURES).mkdir(parents=True, exist_ok=True)
        remember_folder(folder)
        self.library = Library(folder)
        self.title("Skin manager - " + str(folder))
        self.selection, self.anchor, self.filter_node = [], None, "all"
        self.download_defaults = None
        self.reload()
        self.known_unsorted = set(self.unsorted_files())
        self.status.configure(text="Opened " + str(folder))

    def reload(self):
        lib = self.library
        self.files = lib.files()
        present = set(self.files)
        stale = [p for p in lib.tags if p not in present]
        for p in stale:
            del lib.tags[p]
        if stale:
            lib.save_tags()
        # The head splits of skins that are gone (deleted outside the app) are forgotten too.
        heads = lib.settings.get("heads", {})
        stale_heads = [p for p in heads if not (lib.root / p).exists()]
        for p in stale_heads:
            del heads[p]
        if stale_heads:
            lib.save_settings()
        self.images.clear()
        self.thumbs.clear()
        self.selection = [f for f in self.selection if f in present]
        self.rebuild_tree()
        self.refresh_grid()

    def image(self, file):
        if file not in self.images:
            self.images[file] = load_skin(self.library.root / file)
        return self.images[file]

    def thumb(self, file):
        if file not in self.thumbs:
            image = self.image(file)
            self.thumbs[file] = scaled(view(image), THUMB_SCALE) if image else None
        return self.thumbs[file]

    def cultures(self):
        found = {sorted_parts(f)[0] for f in self.files if sorted_parts(f)}
        return sorted(found | set(self.library.settings.get("cultures", [])))

    def categories(self):
        found = {sorted_parts(f)[1] for f in self.files if sorted_parts(f)} | set(self.library.settings.get("categories", []))
        return DEFAULT_CATEGORIES + sorted(found - set(DEFAULT_CATEGORIES))

    def all_tags(self):
        found = {t for tags in self.library.tags.values() for t in tags}
        return DEFAULT_TAGS + sorted(found - set(DEFAULT_TAGS))

    def tag_shown(self, file):
        tags = self.library.tags_of(file)
        if not tags:
            var = self.tag_vars.get(NO_TAG)
            return var is None or var.get()
        return any(self.tag_vars[t].get() if t in self.tag_vars else True for t in tags)

    # The checkboxes that show or hide skins by tag.
    def rebuild_tag_bar(self):
        tags = self.all_tags() + [NO_TAG]
        if list(self.tag_vars) == tags:
            return
        for child in self.tag_bar.winfo_children():
            child.destroy()
        ttk.Label(self.tag_bar, text="Show tags:").pack(side="left", padx=(0, 6))
        old = self.tag_vars
        self.tag_vars = {}
        for tag in tags:
            var = tk.BooleanVar(value=old[tag].get() if tag in old else tag != TAG_GENERATED)
            self.tag_vars[tag] = var
            ttk.Checkbutton(self.tag_bar, text=tag, variable=var, command=self.on_tag_filter).pack(side="left", padx=4)

    def on_tag_filter(self):
        self.rebuild_tree()
        self.refresh_grid()

    def add_name(self, field):
        kind = "culture" if field == "culture" else "category"
        name = simpledialog.askstring("New " + kind, "Name of the new %s (lowercase letters, digits, _ or -),\n"
                                      "e.g. viking. It's the folder name the plugin uses:" % kind, parent=self)
        if not name:
            return
        name = name.strip().lower().replace(" ", "_")
        if not NAME_PATTERN.match(name):
            messagebox.showwarning("Skin manager", "Use lowercase letters, digits, _ or - only.")
            return
        key = "cultures" if field == "culture" else "categories"
        if name not in self.library.settings.setdefault(key, []):
            self.library.settings[key].append(name)
            self.library.save_settings()
        self.rebuild_tree()
        self.fields[field][0].set(name)
        if self.selection:
            self.apply()
        else:
            self.status.configure(text="Added the %s %s. Select skins and pick it to sort them in it." % (kind, name))

    # ---- Tree ----

    def rebuild_tree(self):
        current = self.filter_node
        self.rebuild_tag_bar()
        self.tree.delete(*self.tree.get_children())
        shown = [f for f in self.files if self.tag_shown(f)]
        sorted_files = [f for f in shown if sorted_parts(f)]
        self.tree.insert("", "end", "all", text="All skins (%d)" % len(shown))
        self.tree.insert("", "end", "unmapped", text="Not sorted (%d)" % (len(shown) - len(sorted_files)))
        self.tree.insert("", "end", "skip", text="Skipped (%d)" % sum(1 for f in shown if self.library.head(f) == SKIP))

        counts = {}
        for f in sorted_files:
            culture, category, gender, _ = sorted_parts(f)
            for key in (culture, culture + "/" + category, culture + "/" + category + "/" + gender):
                counts[key] = counts.get(key, 0) + 1
        for culture in self.library.settings.get("cultures", []):
            counts.setdefault(culture, 0)
        for key in sorted(counts, key=lambda k: (k.count("/"), k)):
            parts = key.split("/")
            parent = "" if len(parts) == 1 else "t:" + "/".join(parts[:-1])
            self.tree.insert(parent, "end", "t:" + key, text="%s (%d)" % (parts[-1], counts[key]), open=False)

        if not self.tree.exists(current):
            current = "all"
        self.filter_node = current
        self.tree.selection_set(current)
        self.tree.see(current)

        self.fields["culture"][1]["values"] = self.cultures()
        self.fields["category"][1]["values"] = self.categories()
        self.fields["gender"][1]["values"] = GENDERS
        self.fields["head"][1]["values"] = HEADS

    def on_tree_select(self, event):
        selected = self.tree.selection()
        if selected and selected[0] != self.filter_node:
            self.filter_node = selected[0]
            self.refresh_grid()
            self.canvas.yview_moveto(0)

    def node_folder(self):
        """(culture, category, gender) of the folder selected on the left, if it's a whole one."""
        if self.filter_node.startswith("t:"):
            parts = self.filter_node[2:].split("/")
            if len(parts) == 3:
                return tuple(parts)
        return None

    def matches(self, file):
        parts = sorted_parts(file)
        node = self.filter_node
        if node == "unmapped":
            ok = parts is None
        elif node == "skip":
            ok = self.library.head(file) == SKIP
        elif node.startswith("t:"):
            wanted = node[2:].split("/")
            ok = parts is not None and list(parts[:len(wanted)]) == wanted
        else:
            ok = True
        text = self.search.get().strip().lower()
        return ok and (not text or text in file.lower()) and self.tag_shown(file)

    # ---- Grid ----

    def refresh_grid(self):
        self.visible = [f for f in self.files if self.matches(f)]
        self.selection = [f for f in self.selection if f in self.visible]
        self.layout_grid()
        self.show_details()

    def label(self, file):
        parts = sorted_parts(file)
        if not parts:
            return Path(file).stem
        # In a culture's folder its number is enough; elsewhere, with the culture.
        return Path(parts[3]).stem if self.filter_node.startswith("t:") else parts[0] + " " + Path(parts[3]).stem

    def layout_grid(self):
        c = self.canvas
        c.delete("all")
        cols = max(1, c.winfo_width() // CELL_W)
        for i, file in enumerate(self.visible):
            x, y = (i % cols) * CELL_W, (i // cols) * CELL_H
            if file in self.selection:
                c.create_rectangle(x + 2, y + 2, x + CELL_W - 2, y + CELL_H - 2, outline=SELECTED, width=3)
            thumb = self.thumb(file)
            if thumb:
                c.create_image(x + CELL_W // 2, y + 8, image=thumb, anchor="n")
            else:
                c.create_text(x + CELL_W // 2, y + 60, text="not a skin", fill="#ffb0b0")
            colour = "#ff9090" if not sorted_parts(file) else "#b8b8b8" if self.library.head(file) == SKIP else "white"
            name = self.label(file)
            c.create_text(x + CELL_W // 2, y + CELL_H - 14, text=name if len(name) <= 13 else name[:12] + "…",
                          fill=colour, font=("Segoe UI", 8))
        rows = (len(self.visible) + cols - 1) // cols
        c.configure(scrollregion=(0, 0, cols * CELL_W, max(rows * CELL_H, c.winfo_height())))
        self.status.configure(text="%d skins shown, %d selected. Red: not sorted yet; grey: skipped."
                                   % (len(self.visible), len(self.selection)))

    def visible_rows(self):
        return max(1, self.canvas.winfo_height() // CELL_H)

    def move_selection(self, dx, dy, extend=False, to=None):
        """Selects the skin next to the last one clicked or reached (dx columns, dy rows away), or the skin
        at index `to`. With extend, the skins from the anchor of the selection to it are selected."""
        if not self.visible:
            return "break"
        cols = max(1, self.canvas.winfo_width() // CELL_W)
        current = self.cursor if getattr(self, "cursor", None) in self.visible else (
            self.selection[-1] if self.selection else None)
        if to is not None:
            index = to % len(self.visible)
        elif current is None:
            index = 0
        else:
            index = self.visible.index(current) + dx + dy * cols
            index = max(0, min(len(self.visible) - 1, index))
        target = self.visible[index]
        self.cursor = target
        if extend and self.anchor in self.visible:
            a, b = sorted((self.visible.index(self.anchor), index))
            self.select(self.visible[a:b + 1])
        else:
            self.anchor = target
            self.select([target])
        self.scroll_to(index)
        return "break"

    def scroll_to(self, index):
        """Scrolls the grid so the skin at this index is in view."""
        cols = max(1, self.canvas.winfo_width() // CELL_W)
        top, height = (index // cols) * CELL_H, self.canvas.winfo_height()
        total = max(1, ((len(self.visible) + cols - 1) // cols) * CELL_H)
        first = self.canvas.canvasy(0)
        if top < first:
            self.canvas.yview_moveto(top / total)
        elif top + CELL_H > first + height:
            self.canvas.yview_moveto(max(0, top + CELL_H - height) / total)

    def file_at(self, event):
        cols = max(1, self.canvas.winfo_width() // CELL_W)
        x, y = self.canvas.canvasx(event.x), self.canvas.canvasy(event.y)
        col, row = int(x // CELL_W), int(y // CELL_H)
        index = row * cols + col
        if col < cols and 0 <= index < len(self.visible):
            return self.visible[index]
        return None

    def on_click(self, event, toggle=False, extend=False):
        self.canvas.focus_set()
        file = self.file_at(event)
        if file is not None:
            self.cursor = file
        if file is None:
            if not toggle and not extend:
                self.select([])
            return
        if extend and self.anchor in self.visible:
            a, b = sorted((self.visible.index(self.anchor), self.visible.index(file)))
            self.select(self.visible[a:b + 1])
            return
        if toggle:
            chosen = [f for f in self.selection if f != file] if file in self.selection else self.selection + [file]
        else:
            chosen = [file]
        self.anchor = file
        self.select(chosen)

    def select(self, files):
        if self.dirty:
            self.apply()
        wanted = set(files)
        self.selection = [f for f in self.visible if f in wanted]
        self.layout_grid()
        self.show_details()

    # ---- Details ----

    def show_details(self):
        self.preview.delete("all")
        self.parts.delete("all")
        self.photo_refs = []
        sel = self.selection
        lib = self.library
        self.dirty = False
        if not sel:
            self.title_label.configure(text="No skin selected")
            self.show_ids([])
            self.path_label.configure(text="Click a skin, or Ctrl+A to select all those shown.")
            for var, _ in self.fields.values():
                var.set("")
            return

        first = sel[0]
        sid, kind = skin_id(first), kind_of(first)
        if sid and kind == FULL:
            title = "Skin %s  (ids %sf full, %sb body, %sc clothes)" % (sid, sid, sid, sid)
        elif sid:
            title = "%s %s  (id %s%s)" % ("Body" if kind == BODY else "Clothes", sid, sid, kind[0])
        else:
            title = self.label(first)
        self.title_label.configure(text=title if len(sel) == 1 else "%d skins selected" % len(sel))
        self.show_ids(sel)
        self.path_label.configure(text=first if len(sel) == 1
                                  else "Changing a field changes it for all of them; " + KEEP + " fields stay as they are.")
        image = self.image(first)
        self.partner_row.pack_forget()
        if image and kind_of(first) in (BODY, CLOTHES) and len(sel) == 1:
            partner = self.partner_of(first)
            if partner:
                other = self.image(partner)
                if other:
                    image = compose(image, other) if kind_of(first) == BODY else compose(other, image)
                self.partner_label.configure(text=("Wearing " if kind_of(first) == BODY else "On ") + self.label(partner)
                                             + " (" + "/".join(sorted_parts(partner)[:3]) + ")")
                self.partner_row.pack(anchor="w", after=self.preview, pady=(2, 0))
        if image:
            for i, back in enumerate((False, True)):
                photo = scaled(view(image, back), PREVIEW_SCALE)
                self.photo_refs.append(photo)
                self.preview.create_image(4 + i * (16 * PREVIEW_SCALE + 16), 4, image=photo, anchor="nw")

        # The parts the generator made of this skin, if it was generated since it was sorted here.
        body, clothes = lib.parts_of(first)
        if body is not None or clothes is not None:
            for i, path in enumerate((body, clothes)):
                x = 4 + i * (16 * PART_SCALE + 16)
                part = load_skin(path) if path is not None and path.exists() else None
                if part:
                    photo = scaled(view(part), PART_SCALE)
                    self.photo_refs.append(photo)
                    self.parts.create_image(x, 4, image=photo, anchor="nw")
                else:
                    self.parts.create_text(x + 24, 50, text="none", fill="#ddd")

        def common(values):
            values = set(values)
            return values.pop() if len(values) == 1 else KEEP

        parts = [sorted_parts(f) or ("", "", "", "") for f in sel]
        self.fields["culture"][0].set(common(p[0] for p in parts))
        self.fields["category"][0].set(common(p[1] for p in parts))
        self.fields["gender"][0].set(common(p[2] for p in parts))
        self.fields["head"][0].set(common(lib.head(f) for f in sel))
        self.fields["tags"][0].set(common(", ".join(lib.tags_of(f)) for f in sel))

    def partner_options(self, part):
        """The parts a part can be shown with: clothes of its culture and gender for a body, bodies of its
        culture and gender for clothes (of any culture if its own has none)."""
        culture, _, gender, _ = sorted_parts(part)
        wanted = CLOTHES if kind_of(part) == BODY else BODY
        files = [f for f in self.library.all_parts(wanted) if sorted_parts(f)[2] == gender]
        own = [f for f in files if sorted_parts(f)[0] == culture]
        return own or files

    def partner_of(self, part):
        partner = self.partners.get(part)
        if partner is None or not (self.library.root / partner).exists():
            options = self.partner_options(part)
            partner = random.choice(options) if options else None
            self.partners[part] = partner
        return partner

    def another_partner(self):
        if len(self.selection) != 1:
            return
        part = self.selection[0]
        options = [o for o in self.partner_options(part) if o != self.partners.get(part)]
        if options:
            self.partners[part] = random.choice(options)
            self.show_details()

    # ---- Actions ----

    def on_type(self, event):
        if event.keysym not in ("Return", "Tab", "Escape"):
            self.dirty = True

    def first_index(self):
        """The place in the grid of the first selected skin."""
        places = [self.visible.index(f) for f in self.selection if f in self.visible]
        return min(places) if places else 0

    def apply(self):
        """Saves the fields to the selected skins (called whenever a field changes)."""
        self.dirty = False
        if not self.selection:
            return
        start = self.first_index()
        lib = self.library
        values = {name: var.get().strip().lower() for name, (var, _) in self.fields.items()}

        # Tags and the head split work for every skin, sorted or not.
        if values["tags"] != KEEP:
            tags = [t.strip().replace(" ", "_") for t in values["tags"].split(",") if t.strip()]
            bad = [t for t in tags if not NAME_PATTERN.match(t)]
            if bad:
                messagebox.showwarning("Skin manager", "Tags are words of lowercase letters, digits, _ or -: " + ", ".join(bad))
                return
            for f in self.selection:
                lib.set_tags(f, tags)
        if values["head"] in HEADS:
            for f in self.selection:
                lib.set_head(f, values["head"])

        for field in ("culture", "category"):
            if values[field] not in (KEEP, "") and not NAME_PATTERN.match(values[field]):
                messagebox.showwarning("Skin manager", "A %s is a folder name: lowercase letters, digits, _ or - only." % field)
                return

        # A new culture, category or gender moves the skin to that folder.
        moved, waiting = 0, 0
        new_selection = []
        for f in self.selection:
            current = sorted_parts(f) or ("", "", "", "")
            culture = values["culture"] if values["culture"] not in (KEEP, "") else current[0]
            category = values["category"] if values["category"] not in (KEEP, "") else (current[1] or DEFAULT_CATEGORY)
            gender = values["gender"] if values["gender"] in GENDERS else current[2]
            if not culture or gender not in GENDERS:
                waiting += 1
                new_selection.append(f)
                continue
            new = lib.sort_into(f, culture, category, gender)
            if new != f:
                moved += 1
                self.known_unsorted.discard(f)
            new_selection.append(new)
        self.selection = new_selection
        lib.save_settings()
        lib.save_tags()
        self.files = lib.files()
        message = "Saved %d skin%s" % (len(self.selection), "s" if len(self.selection) > 1 else "")
        if moved:
            message += ", %d moved" % moved
        if waiting:
            message += ". Choose a culture and a gender to sort the %d not sorted yet" % waiting
        self.save(message + ". Generate parts to make their parts again.", start)
        # Skins not sorted yet have no culture, category or gender to show: keep what was just chosen for
        # them in the fields, so the rest can be chosen next (they're sorted once culture and gender are set).
        if waiting:
            for name in ("culture", "category", "gender"):
                if values[name] not in (KEEP, ""):
                    self.fields[name][0].set(values[name])

    def skip(self):
        if not self.selection:
            return
        start = self.first_index()
        for f in self.selection:
            self.library.set_head(f, SKIP)
        self.library.save_settings()
        self.save("%d skins skipped: the generator leaves them out." % len(self.selection), start)

    def save(self, message, start=0):
        """Shows the library again after an edit. Edited skins that left the folder shown are followed to
        their new folder if Ctrl is held; otherwise the folder stays, and the skin now in their place is
        selected, to go on with the next one."""
        self.images.clear()
        self.thumbs.clear()
        follow = self.ctrl_down
        if follow:
            self.follow_selection()
        self.rebuild_tree()
        self.refresh_grid()
        if not follow and not self.selection and self.visible:
            index = min(start, len(self.visible) - 1)
            self.anchor = self.cursor = self.visible[index]
            self.select([self.visible[index]])
            self.scroll_to(index)
            message += " Hold Ctrl while editing to follow the skins to their new folder."
        self.status.configure(text=message)

    # After an edit made with Ctrl held, the selected skins may have left the folder shown (e.g. moved to
    # another category): show the folder they're all in now (or the closest one that has them all).
    def follow_selection(self):
        if not self.selection or all(self.matches(f) for f in self.selection):
            return
        parts = [sorted_parts(f) for f in self.selection]
        node = "all"
        if any(p is None for p in parts):
            node = "unmapped" if all(p is None for p in parts) else "all"
        else:
            for depth in (3, 2, 1):
                if len({p[:depth] for p in parts}) == 1:
                    node = "t:" + "/".join(parts[0][:depth])
                    break
        self.filter_node = node
        if self.search.get().strip() and not all(self.matches(f) for f in self.selection):
            self.search.set("")

    # ---- Adding skins ----

    def unsorted_files(self):
        folder = self.library.root / UNSORTED
        if not folder.is_dir():
            return []
        return [UNSORTED + "/" + p.name for p in folder.iterdir() if p.suffix.lower() == ".png"]

    def file_new(self, path, tag, folder):
        """Tags a new skin of _unsorted/ and, with a folder (culture, category, gender), sorts it."""
        lib = self.library
        lib.set_tags(path, lib.tags_of(path) + [tag])
        if folder:
            path = lib.sort_into(path, *folder)
        return path

    def add_skins(self):
        # Opens where skins were added from last time.
        last = read_json(USER_SETTINGS).get("add_from")
        paths = filedialog.askopenfilenames(title="Add skins", filetypes=[("Minecraft skins", "*.png")], parent=self,
                                            initialdir=last if last and Path(last).is_dir() else None)
        if not paths:
            return
        remember("add_from", str(Path(paths[0]).parent))
        lib = self.library
        target = lib.root / UNSORTED
        target.mkdir(parents=True, exist_ok=True)
        # New skins go to the folder selected on the left, if it's a whole one (culture, category, gender).
        folder = self.node_folder()
        added, rejected = [], []
        for p in paths:
            source = Path(p)
            if load_skin(source) is None:
                rejected.append(source.name)
                continue
            dest = target / source.name
            n = 2
            while dest.exists():
                dest = target / ("%s_%d%s" % (source.stem, n, source.suffix))
                n += 1
            shutil.copy2(source, dest)
            rel = UNSORTED + "/" + dest.name
            self.known_unsorted.add(rel)
            added.append(self.file_new(rel, TAG_ADDED, folder))
        lib.save_settings()
        lib.save_tags()
        if rejected:
            messagebox.showwarning("Skin manager", "Not 64x64 or 64x32 skins, left out:\n" + "\n".join(rejected))
        if not added:
            return
        if not folder:
            self.filter_node = "unmapped"
        self.reload()
        self.select(added)
        self.status.configure(text="Added %d skins%s." % (len(added), "" if folder else
                              " to \"Not sorted\": choose their culture and gender"))

    def open_namemc(self):
        try:
            import webview  # noqa: F401  (only checked here: the browser runs in its own process)
        except ImportError:
            messagebox.showerror("Skin manager", "The NameMC browser needs pywebview:\n\npip install pywebview")
            return
        query = simpledialog.askstring("Search NameMC", "Search skins by tag (e.g. knight, peasant, suit),\n"
                                       "or leave empty for trending skins:", parent=self)
        if query is None:
            return
        # Downloaded skins are sorted in the folder selected on the left, if it's a whole one.
        self.download_defaults = self.node_folder()
        tag = re.sub(r"[^a-z0-9-]+", "-", query.strip().lower()).strip("-")
        url = NAMEMC + ("/minecraft-skins/tag/" + tag if tag else "/minecraft-skins/trending")
        subprocess.Popen([windowless_python(), str(Path(__file__).resolve()), "--namemc", str(self.library.skins), url],
                         creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        where = ("sorted in " + "/".join(self.download_defaults)) if self.download_defaults else 'in "Not sorted"'
        self.status.configure(text="NameMC opens in its own window. Downloaded skins appear here, %s." % where)

    # Skins downloaded from NameMC land in _unsorted/: they show up here as they come.
    def watch_unsorted(self):
        try:
            new = [f for f in self.unsorted_files() if f not in self.known_unsorted]
            if new:
                self.known_unsorted.update(new)
                downloaded = [f for f in new if Path(f).name.startswith("namemc_")]
                for f in downloaded:
                    self.file_new(f, TAG_DOWNLOADED, self.download_defaults)
                self.library.save_settings()
                self.library.save_tags()
                self.reload()
                if downloaded:
                    self.status.configure(text="%d skin%s downloaded from NameMC." % (len(downloaded), "s" if len(downloaded) > 1 else ""))
        finally:
            self.after(2000, self.watch_unsorted)

    def close(self):
        if self.dirty:
            self.apply()
        self.destroy()

    def remove_selected(self):
        sel = list(self.selection)
        if not sel:
            return
        if not messagebox.askyesno("Remove skins", "Remove %d skin%s?\n\nThe files are moved to src/skins/%s/, "
                                   "and the parts of full skins removed." % (len(sel), "s" if len(sel) > 1 else "", REMOVED)):
            return
        for f in sel:
            self.library.remove(f)
            self.known_unsorted.discard(f)
        self.library.save_settings()
        self.library.save_tags()
        self.selection = []
        self.reload()
        self.status.configure(text="Removed %d skins (moved to src/skins/%s/)." % (len(sel), REMOVED))

    def show_ids(self, files):
        """Shows the ids of the selected skins in the id field, with a button to copy each one (one skin) or
        all of them (several)."""
        for child in self.copy_buttons.winfo_children():
            child.destroy()
        if len(files) == 1:
            ids = ids_of(files[0])
            self.ids_var.set("  ".join(i for _, i in ids))
            for what, i in ids:
                ttk.Button(self.copy_buttons, text="Copy %s id" % what,
                           command=lambda i=i: self.copy([i])).pack(side="left", padx=(0, 4))
        else:
            ids = self.main_ids(files)
            self.ids_var.set("  ".join(ids))
            if ids:
                ttk.Button(self.copy_buttons, text="Copy the %d ids" % len(ids),
                           command=lambda: self.copy(self.main_ids(self.selection))).pack(side="left")

    def main_ids(self, files):
        """The id of each skin: a full skin's (f), or a part's (b or c)."""
        return [ids_of(f)[0][1] for f in files if ids_of(f)]

    def copy(self, ids):
        if not ids:
            self.status.configure(text="These skins have no id yet: sort them first.")
            return
        self.clipboard_clear()
        self.clipboard_append("\n".join(ids))
        self.status.configure(text="Copied %s." % (ids[0] if len(ids) == 1 else "%d ids" % len(ids)))

    # Right-click on a skin: a menu to copy its ids (or those of the selected skins).
    def on_right_click(self, event):
        file = self.file_at(event)
        if file is None:
            return
        if file not in self.selection:
            self.anchor = file
            self.select([file])
        menu = tk.Menu(self, tearoff=0)
        if len(self.selection) > 1:
            menu.add_command(label="Copy the ids of the %d selected skins" % len(self.selection),
                             command=lambda: self.copy(self.main_ids(self.selection)))
        else:
            for what, i in ids_of(file):
                menu.add_command(label="Copy %s id  %s" % (what, i), command=lambda i=i: self.copy([i]))
        if menu.index("end") is None:
            menu.add_command(label="No id: not sorted yet", state="disabled")
        menu.tk_popup(event.x_root, event.y_root)

    def show_file(self):
        if not self.selection:
            return
        path = self.library.root / self.selection[0]
        if sys.platform == "win32":
            subprocess.Popen(["explorer", "/select,", str(path)])
        else:
            subprocess.Popen(["xdg-open", str(path.parent)])

    # ---- Tools ----

    def generate(self):
        self.run_tool("Generate parts", ["tools/SkinPartsGenerator.java", str(self.library.skins)], self.reload)

    def paint(self):
        dialog = tk.Toplevel(self)
        dialog.title("Paint skins")
        dialog.transient(self)
        dialog.resizable(False, False)
        frame = ttk.Frame(dialog, padding=12)
        frame.pack(fill="both")
        ttk.Label(frame, text="Paints new bodies and clothes among the parts, tagged \"generated\",\n"
                              "replacing those painted before for the culture(s) painted.",
                  foreground="#555").grid(row=0, column=0, columnspan=2, sticky="w", pady=(0, 8))
        last = self.library.settings.get("paint", {})
        ttk.Label(frame, text="Culture").grid(row=1, column=0, sticky="w", pady=3)
        culture_var = tk.StringVar(value=last.get("culture", ALL_CULTURES))
        ttk.Combobox(frame, textvariable=culture_var, values=[ALL_CULTURES] + PAINTED_CULTURES, state="readonly",
                     width=14).grid(row=1, column=1, sticky="w", padx=(10, 0), pady=3)
        inputs = {}
        for row, (key, label, default, low, high) in enumerate([
                ("bodies", "Bodies per culture and gender", 12, 0, 1000),
                ("clothes", "Clothes per culture and gender", 24, 0, 1000),
                ("seed", "Seed (same seed, same skins)", 1234, -2 ** 31, 2 ** 31 - 1)], start=2):
            ttk.Label(frame, text=label).grid(row=row, column=0, sticky="w", pady=3)
            var = tk.StringVar(value=str(last.get(key, default)))
            ttk.Spinbox(frame, textvariable=var, from_=low, to=high, width=12).grid(row=row, column=1, sticky="w", padx=(10, 0), pady=3)
            inputs[key] = var

        def start():
            try:
                values = {k: int(v.get().strip()) for k, v in inputs.items()}
            except ValueError:
                messagebox.showwarning("Skin manager", "Enter whole numbers.", parent=dialog)
                return
            if values["bodies"] < 0 or values["clothes"] < 0:
                messagebox.showwarning("Skin manager", "Bodies and clothes can't be negative.", parent=dialog)
                return
            culture = culture_var.get()
            self.library.settings["paint"] = dict(values, culture=culture)
            self.library.save_settings()
            dialog.destroy()
            lib = self.library
            cultures = PAINTED_CULTURES if culture == ALL_CULTURES else [culture]
            self.run_tool("Paint skins", ["tools/SkinPartsPainter.java", str(lib.root / PAINTING),
                                          str(values["bodies"]), str(values["clothes"]), str(values["seed"]),
                                          str(lib.skins / PREVIEWS), ",".join(cultures)],
                          lambda: self.file_painted(cultures))

        buttons = ttk.Frame(frame)
        buttons.grid(row=5, column=0, columnspan=2, sticky="e", pady=(10, 0))
        ttk.Button(buttons, text="Paint", command=start).pack(side="left", padx=4)
        ttk.Button(buttons, text="Cancel", command=dialog.destroy).pack(side="left")
        dialog.bind("<Return>", lambda e: start())
        dialog.bind("<Escape>", lambda e: dialog.destroy())
        dialog.update_idletasks()
        dialog.geometry("+%d+%d" % (self.winfo_rootx() + (self.winfo_width() - dialog.winfo_width()) // 2,
                                    self.winfo_rooty() + (self.winfo_height() - dialog.winfo_height()) // 3))
        dialog.grab_set()

    def file_painted(self, cultures=None):
        """Replaces the painted parts with those just painted."""
        file_painted(self.library, cultures)
        self.reload()

    def run_tool(self, title, args, on_done):
        java = find_java()
        if java is None:
            messagebox.showerror("Skin manager", "Java wasn't found. Install Java 17 or newer, or set JAVA_HOME.")
            return
        window = tk.Toplevel(self)
        window.title(title)
        window.geometry("820x420")
        text = tk.Text(window, wrap="none", font=("Consolas", 9))
        text.pack(fill="both", expand=True)
        text.insert("end", "Running " + " ".join(["java"] + args) + "\n\n")
        lines = queue.Queue()

        def work():
            try:
                process = subprocess.Popen([java] + args, cwd=PROJECT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                           text=True, encoding="utf-8", errors="replace",
                                           creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
                for line in process.stdout:
                    lines.put(line)
                code = process.wait()
                lines.put("\nDone (exit code %d).\n" % code)
                lines.put(code)
            except Exception as e:
                lines.put("\nCould not run Java: %s\n" % e)
                lines.put(1)

        def poll():
            try:
                while True:
                    line = lines.get_nowait()
                    if isinstance(line, int):
                        if line == 0:
                            on_done()
                        else:
                            self.reload()
                        if window.winfo_exists():
                            text.insert("end", "Library updated.\n" if line == 0 else "")
                        return
                    text.insert("end", line)
                    text.see("end")
            except queue.Empty:
                pass
            if window.winfo_exists():
                window.after(100, poll)
            else:
                self.after(100, poll)

        threading.Thread(target=work, daemon=True).start()
        poll()


def file_painted(lib, cultures=None):
    """Files the bodies and clothes SkinPartsPainter painted into _painting/ (with its manifest.tsv) among the
    parts: those painted before (tagged "generated") for these cultures (None: all) are deleted, the new
    ones numbered and tagged "generated"."""
    painting = lib.root / PAINTING
    manifest = painting / "manifest.tsv"
    if not manifest.exists():
        return 0
    painted_before = [p for p, tags in lib.tags.items() if TAG_GENERATED in tags
                      and (cultures is None or (sorted_parts(p) or ("",))[0] in cultures)]
    for path in painted_before:
        file = lib.root / path
        if file.exists():
            file.unlink()
            lib.prune(file)
        lib.tags.pop(path, None)
        lib.settings.setdefault("heads", {}).pop(path, None)
    count = 0
    taken = set()   # numbers given in this run
    for line in manifest.read_text(encoding="utf-8").splitlines():
        cols = line.split("\t")
        if len(cols) < 5 or not (painting / cols[0]).exists():
            continue
        name, culture, category, gender, mode = cols[:5]
        number = lib.next_number(taken)
        taken.add(number)
        path = make_path(culture, BODY if mode == "body-only" else CLOTHES, category, gender, number_name(number))
        target = lib.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        (painting / name).replace(target)
        lib.set_tags(path, [TAG_GENERATED])
        count += 1
    shutil.rmtree(painting, ignore_errors=True)
    lib.save_settings()
    lib.save_tags()
    return count


# ---- NameMC browser (its own process: pywebview and tkinter both need the main thread) ----

# Added to every NameMC page: a download button on each skin of a list, and a big one on a skin's page.
# The skin's PNG is fetched from NameMC by the page itself (/texture/<id>.png) and handed to Python.
NAMEMC_SCRIPT = r"""
(function () {
  if (window.__skinManager) return;
  window.__skinManager = true;

  // Without NameMC's header, footer, ads and pop-ups: only the skins.
  var style = document.createElement('style');
  style.textContent = '#header, footer, .ad-container, .mpu-container, .mobile-mpu-container, [id^="nn_"],'
    + ' [id^="google_ads"], [id^="adngin"], [id*="sticky" i], [class*="sticky-ad" i]'
    + ' { display: none !important; } body { padding-top: 12px !important; }';
  document.documentElement.appendChild(style);

  // The cookie banner: accept it (as asked), then hide what's left of it.
  function acceptCookies() {
    var buttons = document.querySelectorAll('button, a[role="button"]');
    for (var i = 0; i < buttons.length; i++) {
      var text = (buttons[i].textContent || '').trim();
      if (/^(alles? akzeptieren|accept all|accept|agree|i agree|alle akzeptieren|tout accepter|accepter)$/i.test(text)) {
        buttons[i].click();
        return true;
      }
    }
    return false;
  }
  // Pop-ups and overlays (consent leftovers, ad walls, sticky videos): anything fixed over the page that
  // isn't ours.
  function hidePopups() {
    document.querySelectorAll('body > *').forEach(function (el) {
      if (el.dataset.skinManager || el.id === 'skin-manager-download' || el.id === 'skin-manager-search') return;
      var css = getComputedStyle(el);
      if ((css.position === 'fixed' || css.position === 'sticky') && parseInt(css.zIndex || '0', 10) > 100) {
        el.style.setProperty('display', 'none', 'important');
      }
    });
    // What the cookie banner leaves once accepted: its privacy settings icon.
    document.querySelectorAll('div[style*="2147483647"]').forEach(function (el) {
      if (!el.querySelector('button') || el.offsetHeight < 100) el.style.setProperty('display', 'none', 'important');
    });
    if (document.body.style.overflow === 'hidden') document.body.style.overflow = '';
    document.documentElement.style.overflow = '';
    document.querySelectorAll('.modal-backdrop').forEach(function (el) { el.remove(); });
  }
  var tries = 0;
  var timer = setInterval(function () {
    acceptCookies();
    hidePopups();
    if (++tries > 40) clearInterval(timer);
  }, 250);

  // A small search box instead of NameMC's header: skins by tag.
  var search = document.createElement('form');
  search.id = 'skin-manager-search';
  search.dataset.skinManager = '1';
  search.style.cssText = 'position:fixed;left:12px;bottom:12px;z-index:99998;display:flex;gap:4px;'
    + 'background:#222;padding:6px;border-radius:8px;box-shadow:0 2px 8px #0006';
  search.innerHTML = '<button type="button" title="Back" style="padding:4px 10px">&#8592;</button>'
    + '<input placeholder="Search skins by tag" style="width:200px;padding:4px 8px">'
    + '<button type="submit" style="padding:4px 10px">Search</button>';
  search.querySelector('button[type=button]').addEventListener('click', function () { history.back(); });
  search.addEventListener('submit', function (e) {
    e.preventDefault();
    var tag = search.querySelector('input').value.trim().toLowerCase().replace(/[^a-z0-9-]+/g, '-').replace(/^-+|-+$/g, '');
    location.href = tag ? '/minecraft-skins/tag/' + tag : '/minecraft-skins/trending';
  });
  function toast(text, ok) {
    var t = document.createElement('div');
    t.textContent = text;
    t.style.cssText = 'position:fixed;left:50%;bottom:24px;transform:translateX(-50%);z-index:99999;padding:10px 16px;'
      + 'border-radius:6px;font:14px sans-serif;color:#fff;background:' + (ok ? '#2e7d32' : '#b23b3b');
    document.body.appendChild(t);
    setTimeout(function () { t.remove(); }, 2500);
  }
  function download(id, button) {
    button.disabled = true;
    fetch('/texture/' + id + '.png').then(function (r) {
      if (!r.ok) throw new Error('HTTP ' + r.status);
      return r.blob();
    }).then(function (blob) {
      return new Promise(function (resolve) {
        var reader = new FileReader();
        reader.onload = function () { resolve(reader.result.split(',')[1]); };
        reader.readAsDataURL(blob);
      });
    }).then(function (data) {
      return window.pywebview.api.save(id, data);
    }).then(function (message) {
      toast(message, message.indexOf('Saved') === 0);
      button.textContent = '\u2713';
    }).catch(function (e) {
      toast('Could not download: ' + e, false);
      button.disabled = false;
    });
  }
  function button(id, big) {
    var b = document.createElement('button');
    b.type = 'button';
    b.textContent = big ? '\u2B07 Download to skins' : '\u2B07';
    b.title = 'Download this skin to the skins folder';
    b.style.cssText = big
      ? 'position:fixed;right:24px;bottom:24px;z-index:99998;padding:12px 18px;font:bold 15px sans-serif;'
        + 'background:#2e7d32;color:#fff;border:none;border-radius:8px;cursor:pointer;box-shadow:0 2px 8px #0006'
      : 'position:absolute;right:4px;top:4px;z-index:50;padding:2px 7px;font:bold 14px sans-serif;'
        + 'background:#2e7d32;color:#fff;border:none;border-radius:4px;cursor:pointer';
    b.addEventListener('click', function (e) { e.preventDefault(); e.stopPropagation(); download(id, b); });
    return b;
  }
  function decorate() {
    var page = location.pathname.match(/^\/skin\/([0-9a-f]+)/);
    if (page && !document.getElementById('skin-manager-download')) {
      var big = button(page[1], true);
      big.id = 'skin-manager-download';
      big.dataset.skinManager = '1';
      document.body.appendChild(big);
    }
    document.querySelectorAll('a[href^="/skin/"]').forEach(function (a) {
      if (a.dataset.skinManager) return;
      var m = a.getAttribute('href').match(/^\/skin\/([0-9a-f]+)$/);
      if (!m || !a.querySelector('canvas, img')) return;
      a.dataset.skinManager = '1';
      var card = a.closest('.card') || a;
      if (getComputedStyle(card).position === 'static') card.style.position = 'relative';
      card.appendChild(button(m[1], false));
    });
  }
  document.body.appendChild(search);
  decorate();
  new MutationObserver(decorate).observe(document.body, { childList: true, subtree: true });
})();
"""


class NameMCApi:
    def __init__(self, skins):
        self.folder = skins / UNSORTED

    def save(self, skin_id, data):
        if not re.fullmatch(r"[0-9a-f]+", skin_id or ""):
            return "Not a NameMC skin."
        path = self.folder / ("namemc_%s.png" % skin_id)
        if path.exists():
            return "Already downloaded (%s)." % path.name
        try:
            raw = base64.b64decode(data)
            if load_skin(io.BytesIO(raw)) is None:
                return "Not a 64x64 or 64x32 skin."
            self.folder.mkdir(parents=True, exist_ok=True)
            # Written under another name first, so the manager never reads half a file.
            temp = path.with_suffix(".part")
            temp.write_bytes(raw)
            temp.replace(path)
            return "Saved as %s." % path.name
        except Exception as e:
            return "Could not save: %s" % e


def run_namemc(skins, url):
    import webview
    window = webview.create_window("NameMC - downloads go to the skin manager", url,
                                   js_api=NameMCApi(skins), width=1280, height=900, maximized=True)
    window.events.loaded += lambda: window.evaluate_js(NAMEMC_SCRIPT)
    webview.start(private_mode=False, storage_path=str(PROJECT / BROWSER_STORAGE))


def windowless_python():
    """pythonw on Windows (no console window), else the current Python."""
    if sys.platform == "win32":
        pythonw = Path(sys.executable).with_name("pythonw.exe")
        if pythonw.exists():
            return str(pythonw)
    return sys.executable


def main():
    # Started with python.exe (double-click, terminal): start again with pythonw.exe, which has no console
    # window, and quit. --console keeps the console, to see errors.
    if "--console" in sys.argv:
        sys.argv.remove("--console")
    elif sys.platform == "win32" and Path(sys.executable).name.lower().startswith("python") \
            and not Path(sys.executable).name.lower().startswith("pythonw") and windowless_python() != sys.executable:
        subprocess.Popen([windowless_python(), str(Path(__file__).resolve())] + sys.argv[1:],
                         creationflags=subprocess.DETACHED_PROCESS | subprocess.CREATE_NEW_PROCESS_GROUP)
        return
    if len(sys.argv) > 1 and sys.argv[1] == "--namemc":
        run_namemc(Path(sys.argv[2]), sys.argv[3])
        return
    if len(sys.argv) > 1:
        skins = Path(sys.argv[1]).resolve()
    else:
        skins = Path(read_json(USER_SETTINGS).get("skins", str(PROJECT / SKINS)))
        if not skins.is_dir():
            skins = PROJECT / SKINS
    (skins / CULTURES).mkdir(parents=True, exist_ok=True)
    remember_folder(skins)
    SkinManager(skins).mainloop()


def remember_folder(skins):
    remember("skins", str(skins))


def remember(key, value):
    """Keeps a value in tools/.mimic_skin_manager.json (the skins folder opened last, where skins were added from)."""
    try:
        values = read_json(USER_SETTINGS)
        values[key] = value
        write_json(USER_SETTINGS, values)
    except OSError:
        pass


if __name__ == "__main__":
    main()

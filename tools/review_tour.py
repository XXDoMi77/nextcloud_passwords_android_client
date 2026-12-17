"""Steps through the pictures of a capture tour so the ones that look wrong can be marked.

    uv run --with pillow python tools/review_tour.py build/dialog-tour

Works on any folder of PNGs, searched through its subfolders, so the theme tour's output can be reviewed the same
way. Marks and notes are saved as they are made, to review.txt (one line per marked picture, for reading) and
review.json (for picking the review up again) in that folder.

A marked picture is one that shows a problem. Space, or the button, marks the current picture and marks it
again to take the mark back; a marked picture has a red frame. What is wrong can be typed into the note field.

Keys: Right / Left to move, Space to mark or unmark, Tab into the note field and Enter to leave it,
F to show only the marked ones, Home / End for the first and last picture.
"""

import json
import sys
import tkinter as tk
from pathlib import Path

from PIL import Image, ImageTk

SKIP = {"contact-sheet.png"}


class Review:
    def __init__(self, folder: Path):
        self.folder = folder
        self.pictures = sorted(p for p in folder.rglob("*.png") if p.name not in SKIP)
        if not self.pictures:
            raise SystemExit(f"No pictures under {folder}")
        self.state_file = folder / "review.json"
        self.notes: dict[str, str] = {}
        if self.state_file.exists():
            self.notes = json.loads(self.state_file.read_text(encoding="utf-8"))
        self.index = 0
        self.only_marked = False
        self.photo = None

        self.root = tk.Tk()
        self.root.geometry("1100x900")
        self.root.configure(bg="#202124")
        self.header = tk.Label(self.root, anchor="w", bg="#202124", fg="#e8eaed", font=("Segoe UI", 12))
        self.header.pack(fill="x", padx=12, pady=(10, 0))
        self.profile = tk.Label(self.root, anchor="w", bg="#202124", fg="#8ab4f8", font=("Segoe UI", 11))
        self.profile.pack(fill="x", padx=12, pady=(2, 4))
        # Packed before the picture so that the picture takes what is left and never pushes these off the window.
        bar = tk.Frame(self.root, bg="#202124")
        bar.pack(side="bottom", fill="x", padx=12, pady=10)
        self.mark = tk.Button(
            bar, font=("Segoe UI", 11, "bold"), width=26, relief="flat", takefocus=0, command=self.toggle
        )
        self.mark.pack(side="left")
        tk.Label(bar, text="What is wrong:", bg="#202124", fg="#9aa0a6", font=("Segoe UI", 11)).pack(
            side="left", padx=(14, 0)
        )
        self.note = tk.Entry(bar, font=("Segoe UI", 11))
        self.note.pack(side="left", fill="x", expand=True, padx=8)
        self.only = tk.Button(bar, font=("Segoe UI", 10), relief="flat", takefocus=0, command=self.filter)
        self.only.pack(side="right")
        tk.Label(
            self.root,
            text="←  →  move between pictures        Space  mark / unmark as a problem        "
            "Tab  into the note and back out        F  show only the marked ones",
            bg="#202124",
            fg="#9aa0a6",
            font=("Segoe UI", 10),
        ).pack(side="bottom", fill="x")
        self.frame = tk.Frame(self.root, bg="#202124", padx=6, pady=6)
        self.frame.pack(fill="both", expand=True)
        self.canvas = tk.Label(self.frame, bg="#202124")
        self.canvas.pack(fill="both", expand=True)

        self.root.bind("<Right>", lambda e: self.guarded(e, lambda: self.move(1)))
        self.root.bind("<Left>", lambda e: self.guarded(e, lambda: self.move(-1)))
        self.root.bind("<space>", lambda e: self.guarded(e, self.toggle))
        self.root.bind("<f>", lambda e: self.guarded(e, self.filter))
        self.root.bind("<Home>", lambda e: self.guarded(e, lambda: self.go(0)))
        self.root.bind("<End>", lambda e: self.guarded(e, lambda: self.go(len(self.shown()) - 1)))
        # Tab goes into the note and back out, and nowhere else: a button that held the focus would take the next
        # Space for itself, and Space has to mean "mark" wherever it is pressed outside the note.
        self.root.bind_all("<Tab>", self.switch_focus)
        self.root.bind_all("<Shift-Tab>", self.switch_focus)
        self.note.bind("<Return>", lambda e: self.leave_note())
        self.note.bind("<Escape>", lambda e: self.leave_note())
        self.canvas.bind("<Configure>", lambda e: self.draw())
        self.root.protocol("WM_DELETE_WINDOW", self.close)
        self.show()

    def guarded(self, event, action):
        """Keys act on the pictures unless they are being typed into the note."""
        if event.widget is self.note:
            return None
        action()
        return "break"

    def key(self, picture: Path) -> str:
        return picture.relative_to(self.folder).as_posix()

    def describe(self, folder: Path) -> str:
        """The screen the pictures in this folder were taken on, if the tour left a note of it."""
        note = folder / "profile.json"
        if not note.exists():
            return ""
        p = json.loads(note.read_text(encoding="utf-8-sig"))
        return (
            f"{p['widthPx']} x {p['heightPx']} px   ·   {p['densityDpi']} dpi   ·   "
            f"{p['widthDp']} x {p['heightDp']} dp   ·   font x{p['fontScale']}   ·   {p['locale']}   ·   {p['like']}"
        )

    def shown(self) -> list[Path]:
        if self.only_marked:
            marked = [p for p in self.pictures if self.key(p) in self.notes]
            if marked:
                return marked
            self.only_marked = False
        return self.pictures

    def current(self) -> Path:
        shown = self.shown()
        self.index = max(0, min(self.index, len(shown) - 1))
        return shown[self.index]

    def keep_note(self):
        key = self.key(self.current())
        if key in self.notes or self.note.get().strip():
            self.notes[key] = self.note.get().strip()
            self.save()

    def switch_focus(self, event=None):
        if self.root.focus_get() is self.note:
            self.leave_note()
        else:
            self.note.focus_set()
            self.note.icursor("end")
        return "break"

    def leave_note(self):
        self.keep_note()
        self.root.focus_set()
        self.show()

    def move(self, step: int):
        self.go(self.index + step)

    def go(self, index: int):
        self.keep_note()
        self.index = index
        self.show()

    def toggle(self):
        key = self.key(self.current())
        if key in self.notes:
            del self.notes[key]
            self.note.delete(0, "end")
        else:
            self.notes[key] = self.note.get().strip()
        self.save()
        self.root.focus_set()
        self.show()

    def filter(self):
        self.keep_note()
        self.only_marked = not self.only_marked
        self.index = 0
        self.root.focus_set()
        self.show()

    def show(self):
        picture = self.current()
        key = self.key(picture)
        marked = key in self.notes
        scope = "marked only, " if self.only_marked else ""
        self.header.configure(
            text=f"{key}    ({scope}{self.index + 1} of {len(self.shown())}, {len(self.notes)} marked as a problem)",
        )
        self.frame.configure(bg="#d93025" if marked else "#202124")
        self.mark.configure(
            text="✖  Marked as a problem (undo)" if marked else "Mark as a problem  (Space)",
            bg="#d93025" if marked else "#3c4043",
            fg="white",
            activebackground="#b3261e" if marked else "#5f6368",
            activeforeground="white",
        )
        self.only.configure(
            text="Show all pictures  (F)" if self.only_marked else "Show only marked  (F)",
            bg="#3c4043",
            fg="white",
        )
        self.profile.configure(text=self.describe(picture.parent))
        self.root.title(f"Tour review - {key}")
        self.note.delete(0, "end")
        self.note.insert(0, self.notes.get(key, ""))
        self.draw()

    def draw(self):
        width, height = self.canvas.winfo_width(), self.canvas.winfo_height()
        if width < 50 or height < 50:
            return
        image = Image.open(self.current())
        scale = min(width / image.width, height / image.height, 1.0)
        image = image.resize((max(1, int(image.width * scale)), max(1, int(image.height * scale))), Image.LANCZOS)
        self.photo = ImageTk.PhotoImage(image)
        self.canvas.configure(image=self.photo)

    def save(self):
        self.state_file.write_text(json.dumps(self.notes, indent=2, ensure_ascii=False), encoding="utf-8")
        lines = [f"{key}: {note}" if note else key for key, note in sorted(self.notes.items())]
        (self.folder / "review.txt").write_text("\n".join(lines) + ("\n" if lines else ""), encoding="utf-8")

    def close(self):
        self.keep_note()
        self.root.destroy()


if __name__ == "__main__":
    Review(Path(sys.argv[1] if len(sys.argv) > 1 else "build/dialog-tour").resolve()).root.mainloop()

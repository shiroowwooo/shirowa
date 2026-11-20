import sqlite3

connection = sqlite3.connect(":memory:")
connection.execute("""
CREATE TABLE library (
    id TEXT NOT NULL PRIMARY KEY,
    title TEXT NOT NULL,
    description TEXT NOT NULL,
    coverUrl TEXT NOT NULL,
    sourceName TEXT NOT NULL,
    latestChapter TEXT NOT NULL,
    lastReadChapter TEXT NOT NULL,
    isFavorite INTEGER NOT NULL,
    addedAt INTEGER NOT NULL
)
""")
connection.execute(
    "INSERT INTO library VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
    ("m1", "Sample", "", "", "Local", "Chapter 2", "Chapter 1", 0, 1),
)
connection.execute("ALTER TABLE library ADD COLUMN lastReadChapterId TEXT NOT NULL DEFAULT ''")
row = connection.execute(
    "SELECT id, lastReadChapter, lastReadChapterId FROM library WHERE id = 'm1'"
).fetchone()
assert row == ("m1", "Chapter 1", ""), row
connection.execute(
    "UPDATE library SET lastReadChapterId = ? WHERE id = ?", ("chapter-uuid", "m1")
)
assert connection.execute(
    "SELECT lastReadChapterId FROM library WHERE id = 'm1'"
).fetchone() == ("chapter-uuid",)
print("Migration3To4Smoke: existing row preserved and chapter ID persisted")

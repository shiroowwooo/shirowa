#!/usr/bin/env python3
"""SQLite smoke test for the Room 4 -> 5 reading-history migration."""
import sqlite3
import re
from pathlib import Path

connection = sqlite3.connect(":memory:")
connection.execute("""
CREATE TABLE library (
    id TEXT NOT NULL PRIMARY KEY,
    title TEXT NOT NULL,
    lastReadChapter TEXT NOT NULL,
    lastReadChapterId TEXT NOT NULL DEFAULT '',
    isFavorite INTEGER NOT NULL,
    addedAt INTEGER NOT NULL
)
""")
connection.executemany(
    "INSERT INTO library(id, title, lastReadChapter, lastReadChapterId, isFavorite, addedAt) VALUES (?, ?, ?, ?, ?, ?)",
    [
        ("older", "Older read title", "Chapter 2", "chapter-old", 0, 100),
        ("newer", "Newer read title", "Chapter 8", "chapter-new", 0, 200),
        ("legacy", "Legacy history", "Chapter 1", "", 0, 50),
        ("unread", "Unread title", "", "", 0, 300),
    ],
)

migration_source = Path(__file__).parents[2] / "app/src/main/java/app/shirowa/data/DatabaseMigrations.kt"
source_text = migration_source.read_text()
match = re.search(r"val MIGRATION_4_5 = object : Migration\(4, 5\) \{(.*?)\n\}", source_text, re.S)
assert match, "MIGRATION_4_5 block not found"
sql_statements = re.findall(r'db\.execSQL\("([^"\n]+)"\)', match.group(1))
assert len(sql_statements) == 3, sql_statements
for statement in sql_statements:
    connection.execute(statement)

columns = {row[1]: row for row in connection.execute("PRAGMA table_info(library)")}
assert columns["lastReadAt"][4] == "0", columns["lastReadAt"]
index_names = {row[1] for row in connection.execute("PRAGMA index_list(library)")}
assert "index_library_lastReadAt_addedAt" in index_names, index_names

dao_source = (Path(__file__).parents[2] / "app/src/main/java/app/shirowa/data/LibraryDao.kt").read_text()
query_match = re.search(r'@Query\("(SELECT \* FROM library WHERE lastReadChapterId != .*?)"\)\s*fun observeHistory', dao_source)
assert query_match, "History DAO query not found"
history_query = query_match.group(1)
rows = connection.execute(history_query.replace("SELECT *", "SELECT id, lastReadAt")).fetchall()
assert rows == [("newer", 200), ("older", 100), ("legacy", 50)], rows

# A page change updates the current chapter, its page, and the title's last-read timestamp.
connection.execute("UPDATE library SET lastReadChapter = ?, lastReadChapterId = ?, lastReadAt = ? WHERE id = ?",
                   ("Chapter 9", "chapter-new", 400, "newer"))
row = connection.execute("SELECT lastReadChapter, lastReadChapterId, lastReadAt FROM library WHERE id = 'newer'").fetchone()
assert row == ("Chapter 9", "chapter-new", 400), row

# Clearing the active chapter removes it from history.
connection.execute("UPDATE library SET lastReadChapter = '', lastReadChapterId = '', lastReadAt = 0 WHERE id = 'newer'")
remaining = connection.execute(history_query.replace("SELECT *", "SELECT id")).fetchall()
assert remaining == [("older",), ("legacy",)], remaining

print("Migration4To5Smoke: 7 checks passed (migration SQL, default, index, legacy preservation, ordering, timestamp update, history clearing).")

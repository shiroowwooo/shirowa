#!/usr/bin/env python3
import sqlite3

conn = sqlite3.connect(':memory:')
conn.execute('''CREATE TABLE library (
 id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, description TEXT NOT NULL,
 coverUrl TEXT NOT NULL, sourceName TEXT NOT NULL, latestChapter TEXT NOT NULL,
 lastReadChapter TEXT NOT NULL, lastReadChapterId TEXT NOT NULL DEFAULT '',
 lastReadAt INTEGER NOT NULL DEFAULT 0, isFavorite INTEGER NOT NULL,
 addedAt INTEGER NOT NULL)''')
conn.execute("INSERT INTO library VALUES ('legacy-1','Legacy title','','','Local','','','',0,0,123)")
conn.execute("ALTER TABLE library ADD COLUMN sourceId TEXT NOT NULL DEFAULT ''")
conn.execute("ALTER TABLE library ADD COLUMN sourceMangaId TEXT NOT NULL DEFAULT ''")
conn.execute("ALTER TABLE library ADD COLUMN sourceUrl TEXT NOT NULL DEFAULT ''")
row = conn.execute('SELECT id,title,sourceId,sourceMangaId,sourceUrl FROM library').fetchone()
assert row == ('legacy-1', 'Legacy title', '', '', '')
conn.execute("INSERT INTO library (id,title,description,coverUrl,sourceName,sourceId,sourceMangaId,sourceUrl,latestChapter,lastReadChapter,lastReadChapterId,lastReadAt,isFavorite,addedAt) VALUES ('native-1','Native title','','','MangaDex','mangadex','remote-id','https://mangadex.org/title/remote-id','','','',0,0,456)")
assert conn.execute("SELECT sourceId,sourceMangaId,sourceUrl FROM library WHERE id='native-1'").fetchone() == ('mangadex','remote-id','https://mangadex.org/title/remote-id')
print('Migration5To6Smoke: legacy rows preserved and native source metadata persisted')

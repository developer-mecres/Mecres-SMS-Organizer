// The database schema, oldest first. Plain SQL so it carries to another database. Never edit an entry that has
// shipped: add the next one. The number applied is kept in the `meta` table.
export const MIGRATIONS = [
  [
    "CREATE TABLE IF NOT EXISTS votes (name TEXT NOT NULL, rail TEXT NOT NULL, voter TEXT NOT NULL, category TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY (name, rail, voter))",
    "CREATE INDEX IF NOT EXISTS votes_voter ON votes (voter, at)",
  ],
  [
    // Which phone sent a vote, as the hash of a secret only that phone holds, so it can see and delete its data.
    "ALTER TABLE votes ADD COLUMN device TEXT",
    "ALTER TABLE votes ADD COLUMN consent TEXT",
    "CREATE INDEX IF NOT EXISTS votes_device ON votes (device)",
    "CREATE INDEX IF NOT EXISTS votes_at ON votes (at)",
    // Message format corrections. `voter` (a salted hash of the network) counts agreement; `device` allows deletion.
    "CREATE TABLE IF NOT EXISTS format_votes (sender TEXT NOT NULL, hash TEXT NOT NULL, voter TEXT NOT NULL, device TEXT, category TEXT NOT NULL, from_category TEXT NOT NULL, country TEXT, locale TEXT, app TEXT, consent TEXT, at INTEGER NOT NULL, PRIMARY KEY (sender, hash, voter))",
    "CREATE INDEX IF NOT EXISTS format_votes_voter ON format_votes (voter, at)",
    "CREATE INDEX IF NOT EXISTS format_votes_device ON format_votes (device)",
    "CREATE INDEX IF NOT EXISTS format_votes_at ON format_votes (at)",
    // The templates themselves, for improving the bundled rules. Never published.
    "CREATE TABLE IF NOT EXISTS templates (hash TEXT PRIMARY KEY, template TEXT NOT NULL, at INTEGER NOT NULL)",
  ],
  [
    // Votes kept as plain counts after "Delete my shared data": what (kind: format or vendor; k1, k2: sender and
    // format hash, or shop name and payment type), which category, how many. No device, network, time, country or
    // language: nothing points back to a phone.
    "CREATE TABLE IF NOT EXISTS folded (kind TEXT NOT NULL, k1 TEXT NOT NULL, k2 TEXT NOT NULL, category TEXT NOT NULL, n INTEGER NOT NULL, PRIMARY KEY (kind, k1, k2, category))",
  ],
  [
    // Count phones, not networks (Arif, 29 Dec 2026). `voter` now holds the phone (its device hash; the network hash
    // for old app versions without one), so the primary key gives one row per phone and older code still works on
    // this database (rollback safe). `net` holds the salted network hash, for the cap of 2 per fixed network; `mobile`
    // marks a vote sent from a mobile carrier's shared address. Existing rows move their device into `voter`.
    "ALTER TABLE format_votes ADD COLUMN net TEXT",
    "ALTER TABLE format_votes ADD COLUMN mobile INTEGER NOT NULL DEFAULT 0",
    "UPDATE format_votes SET net = voter, voter = device WHERE device IS NOT NULL AND net IS NULL",
    "CREATE INDEX IF NOT EXISTS format_votes_net ON format_votes (net)",
    "ALTER TABLE votes ADD COLUMN net TEXT",
    "ALTER TABLE votes ADD COLUMN mobile INTEGER NOT NULL DEFAULT 0",
    "UPDATE votes SET net = voter, voter = device WHERE device IS NOT NULL AND net IS NULL",
    "CREATE INDEX IF NOT EXISTS votes_net ON votes (net)",
    // When each code first voted, for the week's wait on mobile carriers. Deleted with the code's data.
    "CREATE TABLE IF NOT EXISTS codes (who TEXT PRIMARY KEY, first_at INTEGER NOT NULL)",
  ],
  [
    // The daily limit per phone (Arif, 30 Dec 2026): how many contributions `who` made on UTC day `day`. Only today's
    // row is kept (the daily purge drops older ones) and "Delete my shared data" removes it. Older code ignores it.
    "CREATE TABLE IF NOT EXISTS quota (who TEXT PRIMARY KEY, day INTEGER NOT NULL, n INTEGER NOT NULL)",
  ],
];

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
];

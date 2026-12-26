// The database schema, oldest first. Plain SQL so it carries to another database. Never edit an entry that has
// shipped: add the next one. The number applied is kept in the `meta` table.
export const MIGRATIONS = [
  [
    "CREATE TABLE IF NOT EXISTS votes (name TEXT NOT NULL, rail TEXT NOT NULL, voter TEXT NOT NULL, category TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY (name, rail, voter))",
    "CREATE INDEX IF NOT EXISTS votes_voter ON votes (voter, at)",
  ],
];

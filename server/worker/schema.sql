-- Mecres Worker D1 schema. The server stores opaque ciphertext, public keys, ids and times only.
CREATE TABLE IF NOT EXISTS device (
  id TEXT PRIMARY KEY,
  pubkey TEXT NOT NULL,          -- Ed25519 public key, base64
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS household (
  id TEXT PRIMARY KEY,
  creator_device TEXT NOT NULL,
  join_token_hash TEXT NOT NULL, -- SHA-256 of the join token derived from the QR's pairing secret
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS member (
  household_id TEXT NOT NULL,
  device_id TEXT NOT NULL,
  sealed_key TEXT,               -- partner's HPKE-sealed message for the creator (opaque)
  hmac TEXT,
  joined_at INTEGER NOT NULL,
  PRIMARY KEY (household_id, device_id)
);
CREATE TABLE IF NOT EXISTS item (
  seq INTEGER PRIMARY KEY AUTOINCREMENT,
  household_id TEXT NOT NULL,
  from_device TEXT NOT NULL,
  client_id TEXT,                -- chosen by the sending phone; a resend after a lost answer is ignored
  blob TEXT NOT NULL,            -- AES-256-GCM ciphertext, base64
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS item_household_seq ON item (household_id, seq);
-- NULL client_id (older builds) never collides: SQLite treats NULLs as distinct in a UNIQUE index.
-- Existing databases: ALTER TABLE item ADD COLUMN client_id TEXT; then this index (not deployed yet on 2026-12-21).
CREATE UNIQUE INDEX IF NOT EXISTS item_client_id ON item (household_id, from_device, client_id);
-- Signatures of state-changing requests seen in the last 10 minutes (replay protection).
CREATE TABLE IF NOT EXISTS seen_request (
  sig TEXT PRIMARY KEY,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS seen_request_created ON seen_request (created_at);
CREATE TABLE IF NOT EXISTS feedback (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  app TEXT NOT NULL,
  category TEXT NOT NULL,
  text TEXT NOT NULL,
  app_version TEXT,
  screenshot TEXT,               -- optional, picked by the user
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS config (
  app TEXT NOT NULL,
  version INTEGER NOT NULL,
  body TEXT NOT NULL,
  sig TEXT NOT NULL,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (app, version)
);

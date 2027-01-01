// SQLite built into Node. For another database (PostgreSQL, Oracle), implement run/all and translate the two
// "ON CONFLICT" statements in core/store.js if that database spells them differently, and transaction(fn) (all or
// nothing, holding the write lock) for schema updates.
import { DatabaseSync } from "node:sqlite";

export function sqlite(path) {
  const db = new DatabaseSync(path);
  // Another process holding the write lock (a second host starting at the same time) is waited for, not an error.
  // Set first: switching to WAL below takes a lock too, and without the wait two hosts opening at once could fail.
  db.exec("PRAGMA busy_timeout = 10000");
  db.exec("PRAGMA journal_mode = WAL");
  return {
    run: (q, ...p) => void db.prepare(q).run(...p),
    all: (q, ...p) => db.prepare(q).all(...p),
    /** Runs fn with the write lock held from the start; all or nothing. */
    transaction: (fn) => {
      db.exec("BEGIN IMMEDIATE");
      try {
        const out = fn();
        db.exec("COMMIT");
        return out;
      } catch (e) {
        db.exec("ROLLBACK");
        throw e;
      }
    },
    close: () => db.close(),
  };
}

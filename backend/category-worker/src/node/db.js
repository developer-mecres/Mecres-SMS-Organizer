// SQLite built into Node. For another database (PostgreSQL, Oracle), implement run/all and translate the two
// "ON CONFLICT" statements in core/store.js if that database spells them differently.
import { DatabaseSync } from "node:sqlite";

export function sqlite(path) {
  const db = new DatabaseSync(path);
  db.exec("PRAGMA journal_mode = WAL");
  return { run: (q, ...p) => void db.prepare(q).run(...p), all: (q, ...p) => db.prepare(q).all(...p), close: () => db.close() };
}

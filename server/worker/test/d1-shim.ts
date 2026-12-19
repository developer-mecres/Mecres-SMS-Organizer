// Minimal D1Database stand-in over node:sqlite so the real schema.sql and SQL run in tests.
import { DatabaseSync } from 'node:sqlite';
import { readFileSync } from 'node:fs';

class Stmt {
  constructor(private db: DatabaseSync, private sql: string, private args: unknown[] = []) {}
  bind(...args: unknown[]) { return new Stmt(this.db, this.sql, args); }
  private conv() { return this.args.map(a => (a instanceof Uint8Array ? a : a === undefined ? null : a)) as any[]; }
  async first<T = Record<string, unknown>>(col?: string): Promise<T | null> {
    const row = this.db.prepare(this.sql).get(...this.conv()) as any;
    if (!row) return null;
    return (col ? row[col] : row) as T;
  }
  async all<T = Record<string, unknown>>() {
    return { results: this.db.prepare(this.sql).all(...this.conv()) as T[], success: true, meta: {} };
  }
  async run() {
    const r = this.db.prepare(this.sql).run(...this.conv());
    return { success: true, meta: { changes: Number(r.changes), last_row_id: Number(r.lastInsertRowid) }, results: [] };
  }
}

export function makeD1(): any {
  const db = new DatabaseSync(':memory:');
  db.exec(readFileSync(new URL('../schema.sql', import.meta.url), 'utf8'));
  return {
    prepare: (sql: string) => new Stmt(db, sql),
    batch: async (stmts: Stmt[]) => Promise.all(stmts.map(s => s.run())),
    exec: async (sql: string) => { db.exec(sql); return { count: 0, duration: 0 }; },
    _raw: db,
  };
}

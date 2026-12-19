import { createHandler, purgeOld, type Env } from './handler';

interface WorkerEnv extends Env {
  PLAY_INTEGRITY_MODE: string;
  ALLOWED_PACKAGES: string;
  RATE_LIMITER?: { limit(opts: { key: string }): Promise<{ success: boolean }> };
}

const handler = createHandler({
  now: () => Date.now(),
  // CHECK AT BUILD: Play Integrity Standard request verification (decodeIntegrityToken with the service account
  // stored as a Worker secret), checking package name in ALLOWED_PACKAGES and app/device verdicts.
  // Until that is wired, "deny" refuses every registration and feedback post: safe by default.
  verifyIntegrity: async (_token, env) => (env as WorkerEnv).PLAY_INTEGRITY_MODE === 'allow-all-dev-only',
  rateLimit: async (key, env) => {
    const rl = (env as WorkerEnv).RATE_LIMITER;
    return rl ? (await rl.limit({ key })).success : true;
  },
});

export default {
  fetch: (req: Request, env: WorkerEnv) => handler(req, env),
  scheduled: async (_e: ScheduledEvent, env: WorkerEnv) => purgeOld(env, Date.now()),
};

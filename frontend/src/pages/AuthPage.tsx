import { useState } from 'react';
import { motion } from 'framer-motion';
import { Lock, ShieldCheck } from 'lucide-react';
import { api, setStoredTokens } from '../api/client';
import type { UserProfile } from '../types/cloudvault';
import { BlockedOperationBanner } from '../components/BlockedOperationBanner';

export function AuthPage({ onAuthenticated }: { onAuthenticated: (user: UserProfile) => void }) {
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<Error | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      const res =
        mode === 'register'
          ? await api.register(name, email, password)
          : await api.login(email, password);
      setStoredTokens(res.accessToken, res.refreshToken);
      onAuthenticated(res.user);
    } catch (err) {
      setError(err as Error);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="flex min-h-screen items-center justify-center bg-gradient-to-br from-navy-950 via-navy-900 to-indigo-950 p-6 text-slate-100">
      <motion.div
        initial={{ opacity: 0, y: 16 }}
        animate={{ opacity: 1, y: 0 }}
        className="grid w-full max-w-4xl overflow-hidden rounded-3xl border border-indigo-400/20 bg-navy-900/90 shadow-2xl backdrop-blur-xl md:grid-cols-2"
      >
        <div className="flex flex-col justify-between bg-gradient-to-br from-indigo-900/50 via-navy-900 to-violet-950/60 p-8">
          <div>
            <div className="inline-flex items-center gap-2.5 rounded-2xl border border-cyan-400/30 bg-cyan-500/10 px-3 py-1.5 text-xs font-medium text-cyan-300">
              <ShieldCheck className="h-4 w-4" /> Zero-Overage Cost Protection Active
            </div>
            <div className="mt-6 flex items-center gap-3">
              <img
                src="/cloudvault-logo.png"
                alt="CloudVault logo"
                className="h-11 w-11 rounded-2xl object-contain bg-white/10 p-1.5 shadow-lg shadow-indigo-600/20"
              />
              <div>
                <h1 className="text-2xl font-bold tracking-tight text-white">CloudVault</h1>
                <p className="text-xs text-lavender-200 text-indigo-200/80">
                  Unified Multi-Cloud Storage Platform
                </p>
              </div>
            </div>
            <p className="mt-6 text-sm leading-relaxed text-slate-300">
              Manage your own <strong className="text-white">Backblaze B2</strong> and{' '}
              <strong className="text-white">Tigris Object Storage</strong> buckets from one encrypted Drive-like
              workspace.
            </p>
          </div>

          <div className="mt-8 space-y-3 rounded-2xl border border-indigo-400/20 bg-navy-950/60 p-4 text-xs text-slate-300">
            <div className="flex items-start gap-2.5">
              <Lock className="mt-0.5 h-4 w-4 shrink-0 text-violet-400" />
              <p>
                <strong className="text-white">BYOS Security:</strong> Provider API keys are encrypted at rest with
                AES-256-GCM and never returned to the browser.
              </p>
            </div>
            <div className="flex items-start gap-2.5">
              <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0 text-cyan-400" />
              <p>
                <strong className="text-white">Default-Deny Guardrails:</strong> Every upload, download, preview, and
                transfer is atomically budget-checked before contacting any cloud provider.
              </p>
            </div>
          </div>
        </div>

        <div className="p-8">
          <div className="mb-6 flex gap-2 rounded-xl bg-navy-950 p-1">
            <button
              type="button"
              onClick={() => {
                setMode('login');
                setError(null);
              }}
              className={`flex-1 rounded-lg py-2 text-sm font-medium transition ${
                mode === 'login' ? 'bg-indigo-600 text-white' : 'text-slate-400 hover:text-white'
              }`}
            >
              Sign In
            </button>
            <button
              type="button"
              onClick={() => {
                setMode('register');
                setError(null);
              }}
              className={`flex-1 rounded-lg py-2 text-sm font-medium transition ${
                mode === 'register' ? 'bg-indigo-600 text-white' : 'text-slate-400 hover:text-white'
              }`}
            >
              Create Account
            </button>
          </div>

          <h2 className="text-xl font-semibold text-white">
            {mode === 'login' ? 'Welcome back' : 'Create your CloudVault account'}
          </h2>
          <p className="mt-1 text-xs text-slate-400">
            {mode === 'login'
              ? 'Sign in to access your encrypted storage connections.'
              : 'You connect your own provider buckets with verified free-tier limits.'}
          </p>

          <form onSubmit={handleSubmit} className="mt-5 space-y-4">
            {error && <BlockedOperationBanner error={error} onDismiss={() => setError(null)} />}
            {mode === 'register' && (
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-300">Full Name</label>
                <input
                  required
                  minLength={2}
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Alex Rivera"
                  className="w-full rounded-xl border border-indigo-400/25 bg-navy-950 px-3.5 py-2.5 text-sm text-white outline-none focus:border-cyan-400"
                />
              </div>
            )}
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-300">Email</label>
              <input
                type="email"
                required
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="you@example.com"
                className="w-full rounded-xl border border-indigo-400/25 bg-navy-950 px-3.5 py-2.5 text-sm text-white outline-none focus:border-cyan-400"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-300">Password</label>
              <input
                type="password"
                required
                minLength={8}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="Minimum 8 characters"
                className="w-full rounded-xl border border-indigo-400/25 bg-navy-950 px-3.5 py-2.5 text-sm text-white outline-none focus:border-cyan-400"
              />
            </div>

            <button
              type="submit"
              disabled={loading}
              className="w-full rounded-xl bg-gradient-to-r from-indigo-600 to-violet-600 py-2.5 text-sm font-semibold text-white shadow-lg shadow-indigo-600/25 transition hover:from-indigo-500 hover:to-violet-500 disabled:opacity-60"
            >
              {loading ? 'Please wait...' : mode === 'login' ? 'Sign In' : 'Register'}
            </button>
          </form>
        </div>
      </motion.div>
    </div>
  );
}

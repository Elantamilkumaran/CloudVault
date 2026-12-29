import { useState } from 'react';
import { CheckCircle2, Moon, Sun, Trash2 } from 'lucide-react';
import { api, clearStoredTokens, CloudVaultApiError } from '../api/client';
import type { ProviderType, UserProfile, UserSettings } from '../types/cloudvault';
import { BlockedOperationBanner } from '../components/BlockedOperationBanner';

export function SettingsPage({
  user,
  settings,
  onUserUpdated,
  onSettingsUpdated,
  onAccountDeleted,
}: {
  user: UserProfile;
  settings: UserSettings;
  onUserUpdated: (user: UserProfile) => void;
  onSettingsUpdated: (settings: UserSettings) => void;
  onAccountDeleted: () => void;
}) {
  const [name, setName] = useState(user.name);
  const [theme, setTheme] = useState<'dark' | 'light'>(settings.theme);
  const [defaultProvider, setDefaultProvider] = useState<string>(settings.defaultStorageProvider ?? '');
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [deletePassword, setDeletePassword] = useState('');
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<CloudVaultApiError | Error | null>(null);

  const handleSaveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setMessage(null);
    try {
      const updatedUser = await api.updateProfile(name);
      const updatedSettings = await api.updateSettings(
        theme,
        defaultProvider ? (defaultProvider as ProviderType) : null
      );
      onUserUpdated(updatedUser);
      onSettingsUpdated(updatedSettings);
      setMessage('Profile & appearance settings saved.');
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  const handleChangePassword = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setMessage(null);
    try {
      await api.changePassword(currentPassword, newPassword);
      setCurrentPassword('');
      setNewPassword('');
      setMessage('Password updated cleanly.');
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  const handleDeleteAccount = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    try {
      await api.deleteAccount(deletePassword);
      clearStoredTokens();
      onAccountDeleted();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  return (
    <div className="max-w-3xl space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">Account &amp; Settings</h1>
        <p className="text-sm text-slate-500 dark:text-slate-400">
          Manage your CloudVault profile, theme, default provider, and security credentials.
        </p>
      </div>

      {error && <BlockedOperationBanner error={error} onDismiss={() => setError(null)} />}
      {message && (
        <div className="flex items-center gap-2 rounded-2xl border border-emerald-500/30 bg-emerald-500/10 p-4 text-sm text-emerald-400">
          <CheckCircle2 className="h-4 w-4" />
          <span>{message}</span>
        </div>
      )}

      <form onSubmit={handleSaveProfile} className="cv-card space-y-4 p-6">
        <h2 className="text-base font-semibold text-slate-900 dark:text-white">Profile &amp; Theme</h2>
        <div className="grid gap-4 sm:grid-cols-2">
          <div>
            <label className="mb-1 block text-xs text-slate-500 dark:text-slate-300">Display Name</label>
            <input
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
              className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-500 dark:text-slate-300">Email</label>
            <input
              disabled
              value={user.email}
              className="w-full rounded-xl border border-slate-200 bg-slate-100 px-3 py-2 text-sm text-slate-500 dark:border-indigo-500/20 dark:bg-navy-950/50 dark:text-slate-400"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-500 dark:text-slate-300">Theme</label>
            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => setTheme('dark')}
                className={`flex flex-1 items-center justify-center gap-2 rounded-xl border py-2 text-xs font-medium ${
                  theme === 'dark'
                    ? 'border-indigo-500 bg-indigo-600 text-white'
                    : 'border-slate-300 text-slate-500 dark:border-indigo-500/30'
                }`}
              >
                <Moon className="h-3.5 w-3.5" /> Dark
              </button>
              <button
                type="button"
                onClick={() => setTheme('light')}
                className={`flex flex-1 items-center justify-center gap-2 rounded-xl border py-2 text-xs font-medium ${
                  theme === 'light'
                    ? 'border-indigo-500 bg-indigo-600 text-white'
                    : 'border-slate-300 text-slate-500 dark:border-indigo-500/30'
                }`}
              >
                <Sun className="h-3.5 w-3.5" /> Light
              </button>
            </div>
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-500 dark:text-slate-300">Default Provider</label>
            <select
              value={defaultProvider}
              onChange={(e) => setDefaultProvider(e.target.value)}
              className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
            >
              <option value="">None</option>
              <option value="BACKBLAZE_B2">Backblaze B2</option>
              <option value="TIGRIS">Tigris Object Storage</option>
            </select>
          </div>
        </div>
        <button type="submit" className="rounded-xl bg-indigo-600 px-5 py-2 text-xs font-semibold text-white">
          Save Changes
        </button>
      </form>

      <form onSubmit={handleChangePassword} className="cv-card space-y-4 p-6">
        <h2 className="text-base font-semibold text-slate-900 dark:text-white">Change Password</h2>
        <div className="grid gap-4 sm:grid-cols-2">
          <input
            type="password"
            required
            placeholder="Current Password"
            value={currentPassword}
            onChange={(e) => setCurrentPassword(e.target.value)}
            className="rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
          />
          <input
            type="password"
            required
            minLength={8}
            placeholder="New Password (min 8 chars)"
            value={newPassword}
            onChange={(e) => setNewPassword(e.target.value)}
            className="rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
          />
        </div>
        <button type="submit" className="rounded-xl bg-indigo-600 px-5 py-2 text-xs font-semibold text-white">
          Update Password
        </button>
      </form>

      <form onSubmit={handleDeleteAccount} className="rounded-2xl border border-rose-500/30 bg-rose-500/5 p-6 space-y-3">
        <h2 className="flex items-center gap-2 text-base font-semibold text-rose-400">
          <Trash2 className="h-4 w-4" /> Delete CloudVault Account
        </h2>
        <p className="text-xs text-slate-500 dark:text-slate-300">
          Deleting your CloudVault account permanently removes your encrypted connection metadata, usage records, and
          session tokens from CloudVault. Your underlying Backblaze B2 / Tigris buckets remain untouched on your
          provider accounts.
        </p>
        <div className="flex flex-wrap gap-3">
          <input
            type="password"
            required
            placeholder="Confirm password to delete"
            value={deletePassword}
            onChange={(e) => setDeletePassword(e.target.value)}
            className="flex-1 rounded-xl border border-rose-500/30 bg-white px-3 py-2 text-sm dark:bg-navy-950 dark:text-white"
          />
          <button type="submit" className="rounded-xl bg-rose-600 px-4 py-2 text-xs font-semibold text-white">
            Delete Account Forever
          </button>
        </div>
      </form>
    </div>
  );
}

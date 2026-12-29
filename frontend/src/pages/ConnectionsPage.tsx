import { useState } from 'react';
import { CheckCircle2, KeyRound, Plus, RefreshCw, ShieldCheck, Trash2 } from 'lucide-react';
import { api, CloudVaultApiError } from '../api/client';
import type { ProviderType, StorageConnection } from '../types/cloudvault';
import { formatDate, providerLabel } from '../utils/format';
import { CostProtectionBadge } from '../components/CostProtectionBadge';
import { BlockedOperationBanner } from '../components/BlockedOperationBanner';

const GB = 1024 * 1024 * 1024;
const MB = 1024 * 1024;

export function ConnectionsPage({
  connections,
  onRefresh,
}: {
  connections: StorageConnection[];
  onRefresh: () => Promise<void>;
}) {
  const [showForm, setShowForm] = useState(false);
  const [provider, setProvider] = useState<ProviderType>('BACKBLAZE_B2');
  const [connectionName, setConnectionName] = useState('');
  const [bucketName, setBucketName] = useState('');
  const [endpoint, setEndpoint] = useState('https://s3.us-east-005.backblazeb2.com');
  const [region, setRegion] = useState('us-east-005');
  const [accessKeyId, setAccessKeyId] = useState('');
  const [secretAccessKey, setSecretAccessKey] = useState('');
  const [dedicatedConfirmed, setDedicatedConfirmed] = useState(true);

  // Explicit configurable allowances (never hardcoded permanent facts)
  const [freeStorageGb, setFreeStorageGb] = useState(5);
  const [reserveStorageMb, setReserveStorageMb] = useState(512);
  const [freeBandwidthGb, setFreeBandwidthGb] = useState(10);
  const [freeWriteRequests, setFreeWriteRequests] = useState(5000);
  const [freeReadRequests, setFreeReadRequests] = useState(20000);

  const [submitting, setSubmitting] = useState(false);
  const [testingId, setTestingId] = useState<string | null>(null);
  const [rotatingId, setRotatingId] = useState<string | null>(null);
  const [rotateKeyId, setRotateKeyId] = useState('');
  const [rotateSecret, setRotateSecret] = useState('');
  const [infoMessage, setInfoMessage] = useState<string | null>(null);
  const [error, setError] = useState<CloudVaultApiError | Error | null>(null);

  const applyProviderDefaults = (next: ProviderType) => {
    setProvider(next);
    if (next === 'BACKBLAZE_B2') {
      setEndpoint('https://s3.us-east-005.backblazeb2.com');
      setRegion('us-east-005');
      setFreeStorageGb(10);
    } else {
      setEndpoint('https://t3.storage.dev');
      setRegion('auto');
      setFreeStorageGb(5);
    }
  };

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    setError(null);
    setInfoMessage(null);
    try {
      await api.createConnection({
        provider,
        connectionName,
        bucketName,
        endpoint,
        region,
        accessKeyId,
        secretAccessKey,
        dedicatedBucketConfirmed: dedicatedConfirmed,
        initialAllowances: {
          freeStorageBytes: Math.max(1, freeStorageGb) * GB,
          storageSafetyReserveBytes: Math.max(10, reserveStorageMb) * MB,
          freeBandwidthBytes: Math.max(1, freeBandwidthGb) * GB,
          bandwidthSafetyReserveBytes: Math.max(50, Math.round((freeBandwidthGb * 1024) / 10)) * MB,
          freeReadRequests: Math.max(10, freeReadRequests),
          readRequestsSafetyReserve: Math.max(5, Math.round(freeReadRequests * 0.1)),
          freeWriteListRequests: Math.max(10, freeWriteRequests),
          writeListRequestsSafetyReserve: Math.max(5, Math.round(freeWriteRequests * 0.1)),
          freeDeleteRequests: 5000,
          deleteRequestsSafetyReserve: 500,
          allowanceSource: 'USER_VERIFIED_BYOS_ALLOWANCE',
          verificationNotes: 'Configured during BYOS connection onboarding',
        },
      });
      setAccessKeyId('');
      setSecretAccessKey('');
      setConnectionName('');
      setBucketName('');
      setShowForm(false);
      setInfoMessage('Connection saved and credentials encrypted at rest. Run "Test & Inventory" to enable uploads.');
      await onRefresh();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    } finally {
      setSubmitting(false);
    }
  };

  const handleTest = async (id: string) => {
    setTestingId(id);
    setError(null);
    setInfoMessage(null);
    try {
      const res = await api.testConnection(id);
      if (!res.reachable) {
        setError(new Error(res.message));
      } else {
        setInfoMessage(
          `${res.message} — Inventoried ${res.inventoriedObjects} existing object(s). Protection status: ${res.costProtectionMode}`
        );
      }
      await onRefresh();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    } finally {
      setTestingId(null);
    }
  };

  const handleDisconnect = async (id: string) => {
    setError(null);
    try {
      await api.disconnectConnection(id);
      await onRefresh();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  const handleRotate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!rotatingId) return;
    setError(null);
    try {
      await api.rotateCredentials(rotatingId, rotateKeyId, rotateSecret);
      setRotatingId(null);
      setRotateKeyId('');
      setRotateSecret('');
      setInfoMessage('Credentials rotated cleanly. Please re-run "Test & Inventory" to verify connectivity.');
      await onRefresh();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
            Storage Connections (BYOS)
          </h1>
          <p className="text-sm text-slate-500 dark:text-slate-400">
            Connect your own Backblaze B2 or Tigris bucket using restricted S3 API keys. Secrets are never shown again.
          </p>
        </div>
        <button
          onClick={() => setShowForm((v) => !v)}
          className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-4 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500"
        >
          <Plus className="h-4 w-4" /> Connect Provider
        </button>
      </div>

      {error && <BlockedOperationBanner error={error} onDismiss={() => setError(null)} />}
      {infoMessage && (
        <div className="flex items-center gap-2.5 rounded-2xl border border-emerald-500/30 bg-emerald-500/10 p-4 text-sm text-emerald-400">
          <CheckCircle2 className="h-4 w-4 shrink-0" />
          <span>{infoMessage}</span>
        </div>
      )}

      {showForm && (
        <form onSubmit={handleCreate} className="cv-card space-y-5 p-6">
          <h2 className="text-base font-semibold text-slate-900 dark:text-white">New BYOS Provider Connection</h2>

          <div className="grid gap-4 md:grid-cols-2">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-500 dark:text-slate-300">Provider</label>
              <select
                value={provider}
                onChange={(e) => applyProviderDefaults(e.target.value as ProviderType)}
                className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
              >
                <option value="BACKBLAZE_B2">Backblaze B2 (S3-Compatible)</option>
                <option value="TIGRIS">Tigris Object Storage (S3-Compatible)</option>
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-500 dark:text-slate-300">
                Connection Name
              </label>
              <input
                required
                value={connectionName}
                onChange={(e) => setConnectionName(e.target.value)}
                placeholder={provider === 'BACKBLAZE_B2' ? 'My Backblaze Vault' : 'My Tigris Vault'}
                className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-500 dark:text-slate-300">Bucket Name</label>
              <input
                required
                value={bucketName}
                onChange={(e) => setBucketName(e.target.value)}
                placeholder={provider === 'BACKBLAZE_B2' ? 'c1test' : 'cloudvault-test-tigris'}
                className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 font-mono text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-500 dark:text-slate-300">Region</label>
              <input
                required
                value={region}
                onChange={(e) => setRegion(e.target.value)}
                className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 font-mono text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
              />
            </div>
            <div className="md:col-span-2">
              <label className="mb-1 block text-xs font-medium text-slate-500 dark:text-slate-300">Endpoint URL</label>
              <input
                required
                value={endpoint}
                onChange={(e) => setEndpoint(e.target.value)}
                className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 font-mono text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-500 dark:text-slate-300">
                {provider === 'BACKBLAZE_B2' ? 'Application Key ID' : 'Access Key ID'}
              </label>
              <input
                required
                value={accessKeyId}
                onChange={(e) => setAccessKeyId(e.target.value)}
                autoComplete="off"
                className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 font-mono text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-500 dark:text-slate-300">
                {provider === 'BACKBLAZE_B2' ? 'Application Key' : 'Secret Access Key'}
              </label>
              <input
                type="password"
                required
                value={secretAccessKey}
                onChange={(e) => setSecretAccessKey(e.target.value)}
                autoComplete="new-password"
                className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 font-mono text-sm dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
              />
            </div>
          </div>

          {/* Verified Allowance Configuration */}
          <div className="rounded-xl border border-indigo-400/20 bg-slate-50 p-4 dark:bg-navy-950/60">
            <p className="flex items-center gap-2 text-xs font-semibold text-indigo-500 dark:text-cyan-300">
              <ShieldCheck className="h-4 w-4" /> Verified Free-Tier Allowance &amp; Safety Reserve
            </p>
            <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
              Enter the verified limits for your bucket. CloudVault enforces a mandatory safety reserve below these limits.
            </p>
            <div className="mt-3 grid gap-3 sm:grid-cols-5">
              <div>
                <label className="block text-[11px] text-slate-400">Storage Limit (GB)</label>
                <input
                  type="number"
                  min={1}
                  value={freeStorageGb}
                  onChange={(e) => setFreeStorageGb(Number(e.target.value))}
                  className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs dark:border-indigo-500/30 dark:bg-navy-900 dark:text-white"
                />
              </div>
              <div>
                <label className="block text-[11px] text-slate-400">Safety Reserve (MB)</label>
                <input
                  type="number"
                  min={10}
                  value={reserveStorageMb}
                  onChange={(e) => setReserveStorageMb(Number(e.target.value))}
                  className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs dark:border-indigo-500/30 dark:bg-navy-900 dark:text-white"
                />
              </div>
              <div>
                <label className="block text-[11px] text-slate-400">Bandwidth (GB)</label>
                <input
                  type="number"
                  min={1}
                  value={freeBandwidthGb}
                  onChange={(e) => setFreeBandwidthGb(Number(e.target.value))}
                  className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs dark:border-indigo-500/30 dark:bg-navy-900 dark:text-white"
                />
              </div>
              <div>
                <label className="block text-[11px] text-slate-400">Write/List Cap</label>
                <input
                  type="number"
                  min={10}
                  value={freeWriteRequests}
                  onChange={(e) => setFreeWriteRequests(Number(e.target.value))}
                  className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs dark:border-indigo-500/30 dark:bg-navy-900 dark:text-white"
                />
              </div>
              <div>
                <label className="block text-[11px] text-slate-400">Read/Get Cap</label>
                <input
                  type="number"
                  min={10}
                  value={freeReadRequests}
                  onChange={(e) => setFreeReadRequests(Number(e.target.value))}
                  className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs dark:border-indigo-500/30 dark:bg-navy-900 dark:text-white"
                />
              </div>
            </div>
          </div>

          <label className="flex items-start gap-2.5 text-xs text-slate-600 dark:text-slate-300">
            <input
              type="checkbox"
              checked={dedicatedConfirmed}
              onChange={(e) => setDedicatedConfirmed(e.target.checked)}
              className="mt-0.5 rounded"
            />
            <span>
              I confirm this bucket is dedicated to CloudVault (external uploads directly through the provider dashboard
              can consume allowance outside CloudVault&apos;s control).
            </span>
          </label>

          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={() => setShowForm(false)}
              className="rounded-xl px-4 py-2 text-xs font-medium text-slate-400 hover:bg-slate-200 dark:hover:bg-navy-800"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={submitting}
              className="rounded-xl bg-indigo-600 px-5 py-2 text-xs font-semibold text-white hover:bg-indigo-500 disabled:opacity-60"
            >
              {submitting ? 'Encrypting & Saving...' : 'Save Encrypted Connection'}
            </button>
          </div>
        </form>
      )}

      {rotatingId && (
        <form onSubmit={handleRotate} className="cv-card space-y-4 p-5">
          <h3 className="text-sm font-semibold text-white">Rotate Provider API Credentials</h3>
          <div className="grid gap-3 sm:grid-cols-2">
            <input
              required
              placeholder="New Access Key ID"
              value={rotateKeyId}
              onChange={(e) => setRotateKeyId(e.target.value)}
              className="rounded-xl border border-indigo-500/30 bg-navy-950 px-3 py-2 font-mono text-sm text-white"
            />
            <input
              required
              type="password"
              placeholder="New Secret Access Key"
              value={rotateSecret}
              onChange={(e) => setRotateSecret(e.target.value)}
              className="rounded-xl border border-indigo-500/30 bg-navy-950 px-3 py-2 font-mono text-sm text-white"
            />
          </div>
          <div className="flex justify-end gap-2">
            <button type="button" onClick={() => setRotatingId(null)} className="px-3 py-1.5 text-xs text-slate-400">
              Cancel
            </button>
            <button type="submit" className="rounded-xl bg-indigo-600 px-4 py-1.5 text-xs font-semibold text-white">
              Update Credentials
            </button>
          </div>
        </form>
      )}

      {/* Connections List */}
      <div className="grid gap-4 md:grid-cols-2">
        {connections.map((conn) => (
          <div key={conn.id} className="cv-card flex flex-col justify-between p-5">
            <div>
              <div className="flex items-start justify-between gap-2">
                <div>
                  <h3 className="text-base font-semibold text-slate-900 dark:text-white">{conn.connectionName}</h3>
                  <p className="text-xs text-slate-500 dark:text-slate-400">{providerLabel(conn.provider)}</p>
                </div>
                <CostProtectionBadge mode={conn.costProtectionMode} />
              </div>

              <div className="mt-4 space-y-1.5 rounded-xl bg-slate-50 p-3 font-mono text-xs text-slate-600 dark:bg-navy-950/70 dark:text-slate-300">
                <div>Bucket: {conn.bucketName}</div>
                <div className="truncate">Endpoint: {conn.endpoint}</div>
                <div>Region: {conn.region}</div>
                <div>Status: {conn.connectionStatus}</div>
                <div>Last Inventory: {formatDate(conn.lastInventoryAt)}</div>
                <div className="text-emerald-500">Credentials: AES-256-GCM Encrypted (Hidden)</div>
              </div>
            </div>

            <div className="mt-4 flex flex-wrap gap-2">
              <button
                onClick={() => handleTest(conn.id)}
                disabled={testingId === conn.id}
                className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-indigo-500"
              >
                <RefreshCw className={`h-3.5 w-3.5 ${testingId === conn.id ? 'animate-spin' : ''}`} />
                Test &amp; Inventory
              </button>
              <button
                onClick={() => setRotatingId(conn.id)}
                className="inline-flex items-center gap-1.5 rounded-xl border border-slate-300 px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-100 dark:border-indigo-500/30 dark:text-slate-200 dark:hover:bg-navy-800"
              >
                <KeyRound className="h-3.5 w-3.5" /> Rotate Keys
              </button>
              <button
                onClick={() => handleDisconnect(conn.id)}
                className="inline-flex items-center gap-1.5 rounded-xl border border-rose-500/30 px-3 py-1.5 text-xs font-medium text-rose-400 hover:bg-rose-500/10"
              >
                <Trash2 className="h-3.5 w-3.5" /> Disconnect
              </button>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

import { useState } from 'react';
import { ArrowRightLeft, Ban, CheckCircle2 } from 'lucide-react';
import { api, CloudVaultApiError } from '../api/client';
import type { FileItem, StorageConnection, TransferItem, TransferType } from '../types/cloudvault';
import { formatBytes, formatDate, providerShortBadge } from '../utils/format';
import { BlockedOperationBanner } from '../components/BlockedOperationBanner';

export function TransfersPage({
  connections,
  files,
  transfers,
  onRefresh,
}: {
  connections: StorageConnection[];
  files: FileItem[];
  transfers: TransferItem[];
  onRefresh: () => Promise<void>;
}) {
  const [sourceFileId, setSourceFileId] = useState('');
  const [destConnectionId, setDestConnectionId] = useState('');
  const [transferType, setTransferType] = useState<TransferType>('COPY');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<CloudVaultApiError | Error | null>(null);
  const [successMsg, setSuccessMsg] = useState<string | null>(null);

  const handleStart = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!sourceFileId || !destConnectionId) return;
    setSubmitting(true);
    setError(null);
    setSuccessMsg(null);
    try {
      const res = await api.createTransfer(sourceFileId, destConnectionId, null, transferType);
      setSuccessMsg(`Transfer ${res.status}: ${res.sourceObjectKey} -> ${res.destinationObjectKey}`);
      await onRefresh();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
      await onRefresh();
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
          Multi-Cloud Transfers
        </h1>
        <p className="text-sm text-slate-500 dark:text-slate-400">
          Stream files between Backblaze B2 and Tigris. Both source egress and destination storage budgets are
          validated before transfer starts.
        </p>
      </div>

      {error && <BlockedOperationBanner error={error} onDismiss={() => setError(null)} />}
      {successMsg && (
        <div className="flex items-center gap-2 rounded-2xl border border-emerald-500/30 bg-emerald-500/10 p-4 text-sm text-emerald-400">
          <CheckCircle2 className="h-4 w-4" />
          <span>{successMsg}</span>
        </div>
      )}

      <form onSubmit={handleStart} className="cv-card grid gap-4 p-6 md:grid-cols-4 md:items-end">
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-500 dark:text-slate-300">Source File</label>
          <select
            required
            value={sourceFileId}
            onChange={(e) => setSourceFileId(e.target.value)}
            className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
          >
            <option value="">Select file...</option>
            {files.map((f) => (
              <option key={f.id} value={f.id}>
                {f.fileName} ({providerShortBadge(f.provider)} • {formatBytes(f.fileSize)})
              </option>
            ))}
          </select>
        </div>

        <div>
          <label className="mb-1 block text-xs font-medium text-slate-500 dark:text-slate-300">
            Destination Provider
          </label>
          <select
            required
            value={destConnectionId}
            onChange={(e) => setDestConnectionId(e.target.value)}
            className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
          >
            <option value="">Select destination...</option>
            {connections.map((c) => (
              <option key={c.id} value={c.id}>
                {c.connectionName} ({providerShortBadge(c.provider)})
              </option>
            ))}
          </select>
        </div>

        <div>
          <label className="mb-1 block text-xs font-medium text-slate-500 dark:text-slate-300">Operation</label>
          <select
            value={transferType}
            onChange={(e) => setTransferType(e.target.value as TransferType)}
            className="w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs dark:border-indigo-500/30 dark:bg-navy-950 dark:text-white"
          >
            <option value="COPY">Copy Across Providers</option>
            <option value="MOVE">Move (Verify Integrity, Then Delete Source)</option>
          </select>
        </div>

        <button
          type="submit"
          disabled={submitting || connections.length < 2}
          className="inline-flex items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-indigo-600 to-violet-600 px-4 py-2.5 text-xs font-semibold text-white hover:from-indigo-500 hover:to-violet-500 disabled:opacity-50"
        >
          <ArrowRightLeft className="h-4 w-4" />
          {submitting ? 'Transferring...' : 'Start Transfer'}
        </button>
      </form>

      <div className="cv-card overflow-x-auto p-5">
        <h2 className="mb-3 text-base font-semibold text-slate-900 dark:text-white">Transfer History</h2>
        {transfers.length === 0 ? (
          <p className="py-6 text-center text-xs text-slate-400">No cross-cloud transfers yet.</p>
        ) : (
          <table className="w-full text-left text-xs">
            <thead className="border-b border-slate-200 text-slate-500 dark:border-indigo-500/20 dark:text-slate-400">
              <tr>
                <th className="py-2 pr-4">Object</th>
                <th className="py-2 pr-4">Type</th>
                <th className="py-2 pr-4">Progress</th>
                <th className="py-2 pr-4">Status</th>
                <th className="py-2 pr-4">Created</th>
                <th className="py-2 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-200 dark:divide-indigo-500/15">
              {transfers.map((t) => {
                const pct = t.totalBytes > 0 ? Math.min(100, Math.round((t.transferredBytes / t.totalBytes) * 100)) : 100;
                return (
                  <tr key={t.id}>
                    <td className="py-2.5 pr-4 font-mono">{t.sourceObjectKey}</td>
                    <td className="py-2.5 pr-4">{t.transferType}</td>
                    <td className="py-2.5 pr-4">
                      <div className="w-36">
                        <div className="mb-0.5 text-[11px] text-slate-400">
                          {formatBytes(t.transferredBytes)} / {formatBytes(t.totalBytes)} ({pct}%)
                        </div>
                        <div className="h-1.5 w-full rounded-full bg-navy-800">
                          <div className="h-full rounded-full bg-cyan-400" style={{ width: `${pct}%` }} />
                        </div>
                      </div>
                    </td>
                    <td className="py-2.5 pr-4">
                      <span
                        className={`rounded-full px-2 py-0.5 text-[11px] font-medium ${
                          t.status === 'COMPLETED'
                            ? 'bg-emerald-500/15 text-emerald-400'
                            : t.status === 'BLOCKED' || t.status === 'FAILED'
                              ? 'bg-rose-500/15 text-rose-400'
                              : 'bg-indigo-500/15 text-indigo-300'
                        }`}
                      >
                        {t.status}
                      </span>
                      {t.errorMessage && <p className="mt-0.5 text-[11px] text-rose-400">{t.errorMessage}</p>}
                    </td>
                    <td className="py-2.5 pr-4 text-slate-400">{formatDate(t.createdAt)}</td>
                    <td className="py-2.5 text-right">
                      {(t.status === 'PENDING' || t.status === 'IN_PROGRESS') && (
                        <button
                          onClick={() => api.cancelTransfer(t.id).then(onRefresh)}
                          className="inline-flex items-center gap-1 text-rose-400 hover:underline"
                        >
                          <Ban className="h-3.5 w-3.5" /> Cancel
                        </button>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}

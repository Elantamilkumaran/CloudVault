import { ArrowRightLeft, Cloud, FileText, HardDrive, ShieldAlert, ShieldCheck, Upload } from 'lucide-react';
import { motion } from 'framer-motion';
import type { CostProtectionStatus, FileItem, StorageConnection, TransferItem } from '../types/cloudvault';
import { formatBytes, formatDate, providerLabel } from '../utils/format';
import { CostProtectionBadge } from '../components/CostProtectionBadge';

export function DashboardPage({
  connections,
  costStatus,
  recentFiles,
  transfers,
  onNavigate,
}: {
  connections: StorageConnection[];
  costStatus: CostProtectionStatus | null;
  recentFiles: FileItem[];
  transfers: TransferItem[];
  onNavigate: (tab: string) => void;
}) {
  const blockedCount = costStatus?.recentBlockedEvents.length ?? 0;
  const warnedConnections =
    costStatus?.connections.filter((c) => c.costProtectionMode !== 'SAFE') ?? [];

  return (
    <motion.div initial={{ opacity: 0 }} animate={{ opacity: 1 }} className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
            CloudVault Overview
          </h1>
          <p className="text-sm text-slate-500 dark:text-slate-400">
            Unified BYOS storage status with strict zero-overage enforcement.
          </p>
        </div>
        <button
          onClick={() => onNavigate('files')}
          className="inline-flex items-center gap-2 rounded-xl bg-gradient-to-r from-indigo-600 to-violet-600 px-4 py-2.5 text-sm font-semibold text-white shadow-md shadow-indigo-600/25 hover:from-indigo-500 hover:to-violet-500"
        >
          <Upload className="h-4 w-4" /> Quick Upload
        </button>
      </div>

      {/* KPI Strip */}
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <div className="cv-card p-5">
          <div className="flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
            <span>Connected Providers</span>
            <Cloud className="h-4 w-4 text-cyan-400" />
          </div>
          <p className="mt-2 text-2xl font-bold text-slate-900 dark:text-white">{connections.length}</p>
          <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
            {connections.filter((c) => c.connectionStatus === 'CONNECTED').length} verified &amp; reachable
          </p>
        </div>

        <div className="cv-card p-5">
          <div className="flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
            <span>Cost Protection</span>
            <ShieldCheck className="h-4 w-4 text-emerald-400" />
          </div>
          <p className="mt-2 text-lg font-bold text-emerald-500">
            {costStatus?.costProtectionEnabled ? 'STRICT ZERO-OVERAGE' : 'UNAVAILABLE'}
          </p>
          <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
            Unknown policy: {costStatus?.unknownUsagePolicy ?? 'BLOCK'}
          </p>
        </div>

        <div className="cv-card p-5">
          <div className="flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
            <span>Blocked Operations</span>
            <ShieldAlert className="h-4 w-4 text-rose-400" />
          </div>
          <p className="mt-2 text-2xl font-bold text-slate-900 dark:text-white">{blockedCount}</p>
          <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
            Prevented before provider execution
          </p>
        </div>

        <div className="cv-card p-5">
          <div className="flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
            <span>Cross-Cloud Transfers</span>
            <ArrowRightLeft className="h-4 w-4 text-violet-400" />
          </div>
          <p className="mt-2 text-2xl font-bold text-slate-900 dark:text-white">{transfers.length}</p>
          <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
            {transfers.filter((t) => t.status === 'COMPLETED').length} completed cleanly
          </p>
        </div>
      </div>

      {/* Warnings if any connection is restricted/blocked/unknown */}
      {warnedConnections.length > 0 && (
        <div className="rounded-2xl border border-amber-500/30 bg-amber-500/10 p-4 text-sm">
          <p className="font-semibold text-amber-500">Provider Allowance Attention Required</p>
          <p className="mt-1 text-xs text-slate-600 dark:text-slate-300">
            {warnedConnections.length} connection(s) are currently in{' '}
            {warnedConnections.map((c) => `${c.connectionName} (${c.costProtectionMode})`).join(', ')}. Operations
            that cannot be proven safe are automatically blocked.
          </p>
        </div>
      )}

      {/* Storage usage by provider */}
      <div className="cv-card p-6">
        <div className="mb-4 flex items-center justify-between">
          <h2 className="flex items-center gap-2 text-base font-semibold text-slate-900 dark:text-white">
            <HardDrive className="h-4 w-4 text-indigo-400" /> Independent Storage &amp; Allowance Status
          </h2>
          <button
            onClick={() => onNavigate('cost-protection')}
            className="text-xs font-medium text-cyan-500 hover:underline"
          >
            View full cost-protection details →
          </button>
        </div>

        {!costStatus || costStatus.connections.length === 0 ? (
          <div className="rounded-xl border border-dashed border-slate-300 p-8 text-center dark:border-indigo-500/30">
            <p className="text-sm text-slate-500 dark:text-slate-400">
              No storage providers connected yet. Connect Backblaze B2 or Tigris to get started.
            </p>
            <button
              onClick={() => onNavigate('connections')}
              className="mt-3 rounded-xl bg-indigo-600 px-4 py-2 text-xs font-semibold text-white hover:bg-indigo-500"
            >
              Add Storage Connection
            </button>
          </div>
        ) : (
          <div className="grid gap-4 md:grid-cols-2">
            {costStatus.connections.map((conn) => {
              const storage = conn.budgets.find((b) => b.resourceType === 'STORAGE_BYTES');
              const limit = storage?.verifiedLimit ?? 0;
              const used = (storage?.recordedUsage ?? 0) + (storage?.reservedUsage ?? 0);
              const pct = limit > 0 ? Math.min(100, Math.round((used / limit) * 100)) : 0;

              return (
                <div
                  key={conn.connectionId}
                  className="rounded-xl border border-slate-200 p-4 dark:border-indigo-500/20 dark:bg-navy-950/60"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div>
                      <p className="font-semibold text-slate-900 dark:text-white">{conn.connectionName}</p>
                      <p className="text-xs text-slate-500 dark:text-slate-400">
                        {providerLabel(conn.provider)} • Bucket: <span className="font-mono">{conn.bucketName}</span>
                      </p>
                    </div>
                    <CostProtectionBadge mode={conn.costProtectionMode} />
                  </div>

                  <div className="mt-4">
                    <div className="mb-1 flex justify-between text-xs text-slate-500 dark:text-slate-300">
                      <span>Used: {storage ? formatBytes(used) : 'UNKNOWN'}</span>
                      <span>
                        Safe left:{' '}
                        {storage?.verificationStatus === 'VERIFIED'
                          ? formatBytes(storage.remainingSafeAllowance)
                          : 'UNKNOWN (Blocked)'}
                      </span>
                    </div>
                    <div className="h-2.5 w-full overflow-hidden rounded-full bg-slate-200 dark:bg-navy-800">
                      <div
                        className={`h-full rounded-full transition-all ${
                          pct > 85 ? 'bg-rose-500' : pct > 65 ? 'bg-amber-500' : 'bg-gradient-to-r from-indigo-500 to-cyan-400'
                        }`}
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* Recent Files + Recent Transfers */}
      <div className="grid gap-6 lg:grid-cols-2">
        <div className="cv-card p-6">
          <div className="mb-3 flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-base font-semibold text-slate-900 dark:text-white">
              <FileText className="h-4 w-4 text-violet-400" /> Recent Files
            </h2>
            <button onClick={() => onNavigate('recent')} className="text-xs text-cyan-500 hover:underline">
              See all
            </button>
          </div>
          {recentFiles.length === 0 ? (
            <p className="py-6 text-center text-xs text-slate-400">No files uploaded yet.</p>
          ) : (
            <div className="divide-y divide-slate-200 dark:divide-indigo-500/15">
              {recentFiles.slice(0, 5).map((f) => (
                <div key={f.id} className="flex items-center justify-between py-2.5 text-sm">
                  <div className="min-w-0 pr-3">
                    <p className="truncate font-medium text-slate-900 dark:text-white">{f.fileName}</p>
                    <p className="text-xs text-slate-500 dark:text-slate-400">
                      {f.connectionName} • {formatDate(f.lastModified)}
                    </p>
                  </div>
                  <span className="shrink-0 font-mono text-xs text-slate-500 dark:text-slate-400">
                    {formatBytes(f.fileSize)}
                  </span>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="cv-card p-6">
          <div className="mb-3 flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-base font-semibold text-slate-900 dark:text-white">
              <ArrowRightLeft className="h-4 w-4 text-cyan-400" /> Recent Multi-Cloud Transfers
            </h2>
            <button onClick={() => onNavigate('transfers')} className="text-xs text-cyan-500 hover:underline">
              See all
            </button>
          </div>
          {transfers.length === 0 ? (
            <p className="py-6 text-center text-xs text-slate-400">No cross-provider transfers yet.</p>
          ) : (
            <div className="divide-y divide-slate-200 dark:divide-indigo-500/15">
              {transfers.slice(0, 5).map((t) => (
                <div key={t.id} className="flex items-center justify-between py-2.5 text-sm">
                  <div className="min-w-0 pr-3">
                    <p className="truncate font-medium text-slate-900 dark:text-white">
                      {t.transferType}: {t.sourceObjectKey}
                    </p>
                    <p className="text-xs text-slate-500 dark:text-slate-400">
                      {formatBytes(t.transferredBytes)} / {formatBytes(t.totalBytes)}
                    </p>
                  </div>
                  <span className="rounded-full bg-indigo-500/15 px-2.5 py-0.5 text-xs font-medium text-indigo-300">
                    {t.status}
                  </span>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </motion.div>
  );
}

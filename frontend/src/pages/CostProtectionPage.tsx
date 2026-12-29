import { useState } from 'react';
import { RefreshCw, ShieldAlert, ShieldCheck } from 'lucide-react';
import { api, CloudVaultApiError } from '../api/client';
import type { CostProtectionStatus } from '../types/cloudvault';
import { formatBytes, formatDate, formatNumber, providerLabel } from '../utils/format';
import { CostProtectionBadge } from '../components/CostProtectionBadge';
import { BlockedOperationBanner } from '../components/BlockedOperationBanner';

export function CostProtectionPage({
  status,
  onRefresh,
}: {
  status: CostProtectionStatus | null;
  onRefresh: () => Promise<void>;
}) {
  const [reconcilingId, setReconcilingId] = useState<string | null>(null);
  const [error, setError] = useState<CloudVaultApiError | Error | null>(null);

  const handleReconcile = async (connectionId: string) => {
    setReconcilingId(connectionId);
    setError(null);
    try {
      await api.reconcileConnection(connectionId);
      await onRefresh();
    } catch (err) {
      setError(err as CloudVaultApiError | Error);
    } finally {
      setReconcilingId(null);
    }
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
          Usage &amp; Strict Cost Protection
        </h1>
        <p className="text-sm text-slate-500 dark:text-slate-400">
          CloudVault blocks operations rather than permitting unverified or over-limit usage.
        </p>
      </div>

      {error && <BlockedOperationBanner error={error} onDismiss={() => setError(null)} />}

      {/* Policy & Honest Disclosure Banner */}
      <div className="rounded-2xl border border-cyan-500/30 bg-gradient-to-r from-indigo-950/70 via-navy-900 to-violet-950/60 p-5 text-slate-200">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <ShieldCheck className="h-5 w-5 text-cyan-400" />
            <span className="font-semibold text-white">
              Default-Deny Enforcement:{' '}
              {status?.zeroOverageMode ? 'ZERO OVERAGE MODE ENABLED' : 'FAIL-CLOSED'}
            </span>
          </div>
          <div className="flex gap-2 font-mono text-xs">
            <span className="rounded-lg bg-navy-950 px-2.5 py-1 text-cyan-300">
              UNKNOWN = {status?.unknownUsagePolicy ?? 'BLOCK'}
            </span>
            <span className="rounded-lg bg-navy-950 px-2.5 py-1 text-violet-300">
              EXCEEDED = {status?.budgetExceededPolicy ?? 'BLOCK'}
            </span>
          </div>
        </div>
        <p className="mt-2.5 text-xs leading-relaxed text-slate-300">
          <strong>Important Disclosure:</strong> CloudVault enforces conservative safety reserves, atomic database
          reservations, and bucket reconciliation to prevent accidental charges, but cannot control external bucket
          activity performed outside CloudVault, provider billing-cycle delays, or provider pricing/term changes.
          Free-tier storage is never unlimited.
        </p>
      </div>

      {/* Per-Connection Budgets */}
      {!status || status.connections.length === 0 ? (
        <div className="cv-card p-8 text-center text-sm text-slate-400">
          Connect a storage provider to view independent storage, request, and bandwidth budgets.
        </div>
      ) : (
        status.connections.map((conn) => (
          <div key={conn.connectionId} className="cv-card p-6">
            <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
              <div>
                <div className="flex items-center gap-2.5">
                  <h2 className="text-lg font-semibold text-slate-900 dark:text-white">{conn.connectionName}</h2>
                  <CostProtectionBadge mode={conn.costProtectionMode} />
                </div>
                <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
                  {providerLabel(conn.provider)} • Bucket: <span className="font-mono">{conn.bucketName}</span> • Last
                  reconciled: {formatDate(conn.lastReconciledAt)}
                </p>
              </div>
              <button
                onClick={() => handleReconcile(conn.connectionId)}
                disabled={reconcilingId === conn.connectionId}
                className="inline-flex items-center gap-1.5 rounded-xl border border-indigo-400/30 px-3 py-1.5 text-xs font-medium text-indigo-500 hover:bg-indigo-500/10 dark:text-indigo-300"
              >
                <RefreshCw className={`h-3.5 w-3.5 ${reconcilingId === conn.connectionId ? 'animate-spin' : ''}`} />
                Reconcile Usage
              </button>
            </div>

            <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-3">
              {conn.budgets.map((b) => {
                const isBytes = b.resourceType !== 'REQUEST_COUNT';
                const fmt = (v: number) => (isBytes ? formatBytes(v) : `${formatNumber(v)} req`);
                const used = b.recordedUsage + b.reservedUsage;
                const pct = b.verifiedLimit > 0 ? Math.min(100, Math.round((used / b.verifiedLimit) * 100)) : 100;
                const isUnknown =
                  b.verificationStatus === 'UNKNOWN' ||
                  b.verificationStatus === 'UNVERIFIED' ||
                  b.verificationStatus === 'STALE';

                return (
                  <div
                    key={b.id}
                    className="rounded-xl border border-slate-200 p-4 dark:border-indigo-500/20 dark:bg-navy-950/70"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-mono text-xs font-semibold text-indigo-500 dark:text-cyan-300">
                        {b.requestClass}
                      </span>
                      <CostProtectionBadge mode={b.verificationStatus} />
                    </div>

                    <div className="mt-3 space-y-1 text-xs text-slate-600 dark:text-slate-300">
                      <div className="flex justify-between">
                        <span>Verified Limit</span>
                        <span className="font-mono">{fmt(b.verifiedLimit)}</span>
                      </div>
                      <div className="flex justify-between">
                        <span>Recorded Usage</span>
                        <span className="font-mono">{isUnknown ? 'UNKNOWN' : fmt(b.recordedUsage)}</span>
                      </div>
                      <div className="flex justify-between">
                        <span>In-Flight Reserved</span>
                        <span className="font-mono">{fmt(b.reservedUsage)}</span>
                      </div>
                      <div className="flex justify-between">
                        <span>Safety Reserve</span>
                        <span className="font-mono text-violet-400">{fmt(b.safetyReserve)}</span>
                      </div>
                      <div className="flex justify-between border-t border-slate-200 pt-1 font-semibold dark:border-indigo-500/20">
                        <span>Safe Remaining</span>
                        <span className="font-mono text-emerald-500">
                          {isUnknown ? 'UNKNOWN (Blocked)' : fmt(b.remainingSafeAllowance)}
                        </span>
                      </div>
                    </div>

                    <div className="mt-3 h-2 w-full overflow-hidden rounded-full bg-slate-200 dark:bg-navy-800">
                      <div
                        className={`h-full rounded-full ${
                          b.remainingSafeAllowance <= 0 || isUnknown
                            ? 'bg-rose-500'
                            : pct > 80
                              ? 'bg-amber-500'
                              : 'bg-indigo-500'
                        }`}
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        ))
      )}

      {/* Blocked Operations Audit */}
      <div className="cv-card p-6">
        <h2 className="mb-3 flex items-center gap-2 text-base font-semibold text-slate-900 dark:text-white">
          <ShieldAlert className="h-4 w-4 text-rose-400" /> Blocked Operations Log
        </h2>
        {!status || status.recentBlockedEvents.length === 0 ? (
          <p className="py-6 text-center text-xs text-slate-400">No blocked operations recorded yet.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="border-b border-slate-200 text-slate-500 dark:border-indigo-500/20 dark:text-slate-400">
                <tr>
                  <th className="py-2 pr-4">Time</th>
                  <th className="py-2 pr-4">Operation</th>
                  <th className="py-2 pr-4">Resource / Class</th>
                  <th className="py-2 pr-4">Reason</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200 dark:divide-indigo-500/15">
                {status.recentBlockedEvents.map((ev) => (
                  <tr key={ev.id}>
                    <td className="py-2.5 pr-4 whitespace-nowrap text-slate-500">{formatDate(ev.timestamp)}</td>
                    <td className="py-2.5 pr-4 font-mono font-medium">{ev.operationType}</td>
                    <td className="py-2.5 pr-4 font-mono">
                      {ev.resourceType} ({ev.requestClass})
                    </td>
                    <td className="py-2.5 text-rose-400">{ev.blockReason}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}

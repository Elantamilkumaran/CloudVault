import { ShieldAlert, X } from 'lucide-react';
import { CloudVaultApiError } from '../api/client';
import { formatBytes } from '../utils/format';

export function BlockedOperationBanner({
  error,
  onDismiss,
}: {
  error: CloudVaultApiError | Error | string | null;
  onDismiss?: () => void;
}) {
  if (!error) return null;

  const isCost = error instanceof CloudVaultApiError && error.isCostBlocked;
  const message = typeof error === 'string' ? error : error.message;
  const details = error instanceof CloudVaultApiError ? error.details : {};
  const remaining = details.remainingSafeAllowance as number | undefined;
  const resourceType = details.resourceType as string | undefined;
  const requestClass = details.requestClass as string | undefined;

  return (
    <div
      role="alert"
      className="flex items-start justify-between gap-3 rounded-2xl border border-rose-500/40 bg-rose-500/10 p-4 text-sm text-rose-200 dark:text-rose-200"
    >
      <div className="flex items-start gap-3">
        <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-rose-400" />
        <div>
          <p className="font-semibold text-rose-700 dark:text-rose-300">
            {isCost ? 'Operation Blocked by Strict Cost Protection' : 'Operation Failed'}
          </p>
          <p className="mt-0.5 text-rose-700/90 dark:text-rose-200/90">{message}</p>
          {isCost && resourceType && (
            <p className="mt-1.5 font-mono text-xs text-rose-600 dark:text-rose-300/80">
              Resource: {resourceType} ({requestClass}) • Remaining safe allowance:{' '}
              {resourceType === 'REQUEST_COUNT'
                ? `${remaining ?? 0} requests`
                : formatBytes(remaining ?? 0)}
            </p>
          )}
        </div>
      </div>
      {onDismiss && (
        <button
          onClick={onDismiss}
          aria-label="Dismiss alert"
          className="rounded-lg p-1 text-rose-400 hover:bg-rose-500/20"
        >
          <X className="h-4 w-4" />
        </button>
      )}
    </div>
  );
}

import { AlertTriangle, CheckCircle2, HelpCircle, Lock, ShieldAlert } from 'lucide-react';
import type { BudgetVerificationStatus, CostProtectionMode } from '../types/cloudvault';

export function CostProtectionBadge({
  mode,
}: {
  mode: CostProtectionMode | BudgetVerificationStatus;
}) {
  const styles: Record<string, { bg: string; label: string; Icon: typeof CheckCircle2 }> = {
    SAFE: {
      bg: 'bg-emerald-500/15 text-emerald-400 border-emerald-500/30',
      label: 'Safe',
      Icon: CheckCircle2,
    },
    VERIFIED: {
      bg: 'bg-emerald-500/15 text-emerald-400 border-emerald-500/30',
      label: 'Verified Safe',
      Icon: CheckCircle2,
    },
    APPROACHING_LIMIT: {
      bg: 'bg-amber-500/15 text-amber-400 border-amber-500/30',
      label: 'Approaching Limit',
      Icon: AlertTriangle,
    },
    RESTRICTED: {
      bg: 'bg-violet-500/15 text-violet-300 border-violet-500/30',
      label: 'Restricted',
      Icon: Lock,
    },
    BLOCKED: {
      bg: 'bg-rose-500/15 text-rose-400 border-rose-500/30',
      label: 'Blocked',
      Icon: ShieldAlert,
    },
    USAGE_UNKNOWN: {
      bg: 'bg-slate-500/20 text-slate-300 border-slate-500/30',
      label: 'Usage Unknown',
      Icon: HelpCircle,
    },
    UNKNOWN: {
      bg: 'bg-slate-500/20 text-slate-300 border-slate-500/30',
      label: 'Usage Unknown',
      Icon: HelpCircle,
    },
    UNVERIFIED: {
      bg: 'bg-slate-500/20 text-slate-300 border-slate-500/30',
      label: 'Unverified',
      Icon: HelpCircle,
    },
    STALE: {
      bg: 'bg-amber-500/15 text-amber-300 border-amber-500/30',
      label: 'Usage Stale',
      Icon: AlertTriangle,
    },
  };

  const current = styles[mode] ?? styles.USAGE_UNKNOWN;
  const Icon = current.Icon;

  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-medium ${current.bg}`}
    >
      <Icon className="h-3.5 w-3.5" />
      {current.label}
    </span>
  );
}

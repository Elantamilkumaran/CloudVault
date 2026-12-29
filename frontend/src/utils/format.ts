import type { ProviderType } from '../types/cloudvault';

export function formatBytes(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || Number.isNaN(bytes)) {
    return 'UNKNOWN';
  }
  if (bytes === 0) return '0 B';
  const k = 1024;
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  const i = Math.min(units.length - 1, Math.floor(Math.log(Math.abs(bytes)) / Math.log(k)));
  const val = bytes / Math.pow(k, i);
  return `${val >= 100 ? val.toFixed(0) : val >= 10 ? val.toFixed(1) : val.toFixed(2)} ${units[i]}`;
}

export function formatNumber(n: number | null | undefined): string {
  if (n === null || n === undefined) return 'UNKNOWN';
  return new Intl.NumberFormat().format(n);
}

export function formatDate(iso: string | null | undefined): string {
  if (!iso) return 'Never';
  return new Date(iso).toLocaleString();
}

export function providerLabel(provider: ProviderType): string {
  return provider === 'BACKBLAZE_B2' ? 'Backblaze B2' : 'Tigris Object Storage';
}

export function providerShortBadge(provider: ProviderType): string {
  return provider === 'BACKBLAZE_B2' ? 'B2' : 'Tigris';
}

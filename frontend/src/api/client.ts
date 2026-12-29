import type {
  ApiErrorPayload,
  AuthResponse,
  ConnectionTestResult,
  CostProtectionStatus,
  FileItem,
  FolderItem,
  ProviderType,
  StorageConnection,
  TransferItem,
  TransferType,
  UsageBudget,
  UsageEvent,
  UserProfile,
  UserSettings,
} from '../types/cloudvault';

export class CloudVaultApiError extends Error {
  readonly code: string;
  readonly status: number;
  readonly details: Record<string, unknown>;

  constructor(status: number, payload: ApiErrorPayload) {
    super(payload.message);
    this.status = status;
    this.code = payload.code;
    this.details = payload.details ?? {};
  }

  get isCostBlocked(): boolean {
    return this.code === 'COST_PROTECTION_BLOCKED' || this.code === 'COST_PROTECTION_FAIL_CLOSED';
  }
}

const ACCESS_KEY = 'cv_access_token';
const REFRESH_KEY = 'cv_refresh_token';

export function getStoredAccessToken(): string | null {
  return localStorage.getItem(ACCESS_KEY);
}

export function setStoredTokens(accessToken: string, refreshToken: string): void {
  localStorage.setItem(ACCESS_KEY, accessToken);
  localStorage.setItem(REFRESH_KEY, refreshToken);
}

export function clearStoredTokens(): void {
  localStorage.removeItem(ACCESS_KEY);
  localStorage.removeItem(REFRESH_KEY);
}

async function tryRefreshToken(): Promise<string | null> {
  const refreshToken = localStorage.getItem(REFRESH_KEY);
  if (!refreshToken) return null;

  const res = await fetch('/api/auth/refresh', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ refreshToken }),
  });
  if (!res.ok) {
    clearStoredTokens();
    return null;
  }
  const data = (await res.json()) as AuthResponse;
  setStoredTokens(data.accessToken, data.refreshToken);
  return data.accessToken;
}

async function request<T>(path: string, init: RequestInit = {}, retryAuth = true): Promise<T> {
  const token = getStoredAccessToken();
  const headers = new Headers(init.headers);
  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }
  if (init.body && !(init.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  const res = await fetch(path, { ...init, headers });
  if (res.status === 401 && retryAuth && !path.startsWith('/api/auth/')) {
    const newAccess = await tryRefreshToken();
    if (newAccess) {
      return request<T>(path, init, false);
    }
  }

  if (!res.ok) {
    let payload: ApiErrorPayload = {
      code: 'HTTP_' + res.status,
      message: res.statusText || 'Request failed',
    };
    try {
      payload = (await res.json()) as ApiErrorPayload;
    } catch {
      // non-JSON fallback
    }
    throw new CloudVaultApiError(res.status, payload);
  }

  if (res.status === 204) {
    return undefined as T;
  }
  return (await res.json()) as T;
}

export const api = {
  // Auth & Settings
  register: (name: string, email: string, password: string) =>
    request<AuthResponse>('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify({ name, email, password }),
    }),

  login: (email: string, password: string) =>
    request<AuthResponse>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email, password }),
    }),

  logout: async () => {
    const refreshToken = localStorage.getItem(REFRESH_KEY);
    try {
      await request('/api/auth/logout', {
        method: 'POST',
        body: JSON.stringify({ refreshToken }),
      });
    } finally {
      clearStoredTokens();
    }
  },

  getProfile: () => request<UserProfile>('/api/auth/me'),

  updateProfile: (name: string) =>
    request<UserProfile>('/api/auth/me', {
      method: 'PATCH',
      body: JSON.stringify({ name }),
    }),

  changePassword: (currentPassword: string, newPassword: string) =>
    request<{ status: string }>('/api/auth/password', {
      method: 'POST',
      body: JSON.stringify({ currentPassword, newPassword }),
    }),

  deleteAccount: (confirmPassword: string) =>
    request<{ status: string }>('/api/auth/account', {
      method: 'DELETE',
      body: JSON.stringify({ confirmPassword }),
    }),

  getSettings: () => request<UserSettings>('/api/settings'),

  updateSettings: (theme: 'dark' | 'light', defaultStorageProvider: ProviderType | null) =>
    request<UserSettings>('/api/settings', {
      method: 'PATCH',
      body: JSON.stringify({ theme, defaultStorageProvider }),
    }),

  // Connections
  listConnections: () => request<StorageConnection[]>('/api/storage/connections'),

  createConnection: (payload: {
    provider: ProviderType;
    connectionName: string;
    bucketName: string;
    endpoint: string;
    region: string;
    accessKeyId: string;
    secretAccessKey: string;
    dedicatedBucketConfirmed: boolean;
    initialAllowances: {
      freeStorageBytes: number;
      storageSafetyReserveBytes: number;
      freeBandwidthBytes: number;
      bandwidthSafetyReserveBytes: number;
      freeReadRequests: number;
      readRequestsSafetyReserve: number;
      freeWriteListRequests: number;
      writeListRequestsSafetyReserve: number;
      freeDeleteRequests: number;
      deleteRequestsSafetyReserve: number;
      allowanceSource: string;
      verificationNotes: string;
    };
  }) =>
    request<StorageConnection>('/api/storage/connections', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  testConnection: (id: string) =>
    request<ConnectionTestResult>(`/api/storage/connections/${id}/test`, { method: 'POST' }),

  reconcileConnection: (id: string) =>
    request<ConnectionTestResult>(`/api/storage/connections/${id}/reconcile`, { method: 'POST' }),

  rotateCredentials: (id: string, accessKeyId: string, secretAccessKey: string) =>
    request<{ status: string }>(`/api/storage/connections/${id}/credentials`, {
      method: 'PATCH',
      body: JSON.stringify({ accessKeyId, secretAccessKey }),
    }),

  disconnectConnection: (id: string) =>
    request<{ status: string }>(`/api/storage/connections/${id}`, { method: 'DELETE' }),

  // Folders
  listFolders: (params: { connectionId?: string; parentFolderId?: string; trashed?: boolean }) => {
    const q = new URLSearchParams();
    if (params.connectionId) q.set('connectionId', params.connectionId);
    if (params.parentFolderId) q.set('parentFolderId', params.parentFolderId);
    if (params.trashed) q.set('trashed', 'true');
    return request<FolderItem[]>(`/api/folders?${q.toString()}`);
  },

  getBreadcrumbs: (folderId: string) => request<FolderItem[]>(`/api/folders/${folderId}/breadcrumbs`),

  createFolder: (connectionId: string, folderName: string, parentFolderId: string | null) =>
    request<FolderItem>('/api/folders', {
      method: 'POST',
      body: JSON.stringify({ connectionId, folderName, parentFolderId }),
    }),

  renameFolder: (folderId: string, folderName: string) =>
    request<FolderItem>(`/api/folders/${folderId}`, {
      method: 'PATCH',
      body: JSON.stringify({ folderName }),
    }),

  restoreFolder: (folderId: string) =>
    request<FolderItem>(`/api/folders/${folderId}/restore`, { method: 'POST' }),

  deleteFolder: (folderId: string, permanent: boolean) =>
    request<{ status: string }>(`/api/folders/${folderId}?permanent=${permanent}`, { method: 'DELETE' }),

  // Files
  listFiles: (params: {
    connectionId?: string;
    folderId?: string;
    search?: string;
    starred?: boolean;
    trashed?: boolean;
    recent?: boolean;
    sortBy?: string;
    sortDir?: string;
  }) => {
    const q = new URLSearchParams();
    if (params.connectionId) q.set('connectionId', params.connectionId);
    if (params.folderId) q.set('folderId', params.folderId);
    if (params.search) q.set('search', params.search);
    if (params.starred) q.set('starred', 'true');
    if (params.trashed) q.set('trashed', 'true');
    if (params.recent) q.set('recent', 'true');
    if (params.sortBy) q.set('sortBy', params.sortBy);
    if (params.sortDir) q.set('sortDir', params.sortDir);
    return request<FileItem[]>(`/api/files?${q.toString()}`);
  },

  uploadFilesWithProgress: (
    connectionId: string,
    folderId: string | null,
    files: File[],
    onProgress: (pct: number) => void,
    abortSignal?: AbortSignal
  ): Promise<FileItem[]> => {
    return new Promise((resolve, reject) => {
      const formData = new FormData();
      files.forEach((f) => formData.append('files', f));

      const xhr = new XMLHttpRequest();
      const q = new URLSearchParams({ connectionId });
      if (folderId) q.set('folderId', folderId);
      xhr.open('POST', `/api/files/upload?${q.toString()}`);
      const token = getStoredAccessToken();
      if (token) xhr.setRequestHeader('Authorization', `Bearer ${token}`);

      if (abortSignal) {
        abortSignal.addEventListener('abort', () => xhr.abort());
      }

      xhr.upload.onprogress = (ev) => {
        if (ev.lengthComputable) {
          onProgress(Math.round((ev.loaded / ev.total) * 100));
        }
      };

      xhr.onload = () => {
        if (xhr.status >= 200 && xhr.status < 300) {
          resolve(JSON.parse(xhr.responseText) as FileItem[]);
        } else {
          try {
            const payload = JSON.parse(xhr.responseText) as ApiErrorPayload;
            reject(new CloudVaultApiError(xhr.status, payload));
          } catch {
            reject(new CloudVaultApiError(xhr.status, { code: 'UPLOAD_FAILED', message: xhr.statusText }));
          }
        }
      };
      xhr.onerror = () =>
        reject(new CloudVaultApiError(0, { code: 'NETWORK_ERROR', message: 'Network error during upload.' }));
      xhr.onabort = () =>
        reject(new CloudVaultApiError(0, { code: 'UPLOAD_CANCELLED', message: 'Upload cancelled.' }));
      xhr.send(formData);
    });
  },

  fetchFileBlob: async (fileId: string, inline: boolean): Promise<Blob> => {
    const token = getStoredAccessToken();
    const res = await fetch(`/api/files/${fileId}/download?inline=${inline}`, {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    });
    if (!res.ok) {
      let payload: ApiErrorPayload = { code: 'HTTP_' + res.status, message: res.statusText };
      try {
        payload = (await res.json()) as ApiErrorPayload;
      } catch {
        // ignore
      }
      throw new CloudVaultApiError(res.status, payload);
    }
    return await res.blob();
  },

  renameFile: (fileId: string, fileName: string) =>
    request<FileItem>(`/api/files/${fileId}/rename`, {
      method: 'PATCH',
      body: JSON.stringify({ fileName }),
    }),

  starFile: (fileId: string, starred: boolean) =>
    request<FileItem>(`/api/files/${fileId}/star`, {
      method: 'PATCH',
      body: JSON.stringify({ starred }),
    }),

  trashFile: (fileId: string) => request<FileItem>(`/api/files/${fileId}/trash`, { method: 'POST' }),

  restoreFile: (fileId: string) => request<FileItem>(`/api/files/${fileId}/restore`, { method: 'POST' }),

  deleteFile: (fileId: string, permanent: boolean) =>
    request<{ status: string }>(`/api/files/${fileId}?permanent=${permanent}`, { method: 'DELETE' }),

  bulkDeleteFiles: (fileIds: string[], permanent: boolean) =>
    request<{ status: string }>('/api/files/bulk-delete', {
      method: 'POST',
      body: JSON.stringify({ fileIds, permanent }),
    }),

  copyFile: (fileId: string, destinationConnectionId: string, destinationFolderId: string | null) =>
    request<FileItem | TransferItem>(`/api/files/${fileId}/copy`, {
      method: 'POST',
      body: JSON.stringify({ destinationConnectionId, destinationFolderId }),
    }),

  moveFile: (fileId: string, destinationConnectionId: string, destinationFolderId: string | null) =>
    request<FileItem | TransferItem>(`/api/files/${fileId}/move`, {
      method: 'POST',
      body: JSON.stringify({ destinationConnectionId, destinationFolderId }),
    }),

  // Transfers
  listTransfers: () => request<TransferItem[]>('/api/transfers'),

  createTransfer: (
    sourceFileId: string,
    destinationConnectionId: string,
    destinationFolderId: string | null,
    transferType: TransferType
  ) =>
    request<TransferItem>('/api/transfers', {
      method: 'POST',
      body: JSON.stringify({ sourceFileId, destinationConnectionId, destinationFolderId, transferType }),
    }),

  cancelTransfer: (transferId: string) =>
    request<TransferItem>(`/api/transfers/${transferId}/cancel`, { method: 'POST' }),

  // Usage & Cost Protection
  getCostProtectionStatus: () => request<CostProtectionStatus>('/api/cost-protection/status'),
  getCostProtectionBudgets: () => request<UsageBudget[]>('/api/cost-protection/budgets'),
  getCostProtectionEvents: (limit = 100) => request<UsageEvent[]>(`/api/cost-protection/events?limit=${limit}`),
};

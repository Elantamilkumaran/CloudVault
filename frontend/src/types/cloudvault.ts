export type ProviderType = 'BACKBLAZE_B2' | 'TIGRIS';

export type ConnectionStatus =
  | 'PENDING_VERIFICATION'
  | 'CONNECTED'
  | 'DEGRADED'
  | 'ERROR'
  | 'DISCONNECTED';

export type CostProtectionMode =
  | 'SAFE'
  | 'APPROACHING_LIMIT'
  | 'RESTRICTED'
  | 'BLOCKED'
  | 'USAGE_UNKNOWN';

export type ResourceType = 'STORAGE_BYTES' | 'REQUEST_COUNT' | 'BANDWIDTH_BYTES';

export type BudgetVerificationStatus =
  | 'VERIFIED'
  | 'UNVERIFIED'
  | 'STALE'
  | 'UNKNOWN'
  | 'RESTRICTED'
  | 'BLOCKED';

export type TransferType = 'COPY' | 'MOVE';
export type TransferStatus =
  | 'PENDING'
  | 'IN_PROGRESS'
  | 'VERIFYING'
  | 'COMPLETED'
  | 'CANCELLED'
  | 'FAILED'
  | 'BLOCKED';

export interface UserProfile {
  id: string;
  name: string;
  email: string;
  role: string;
  createdAt: string;
}

export interface AuthResponse {
  accessToken: string;
  refreshToken: string;
  expiresInSeconds: number;
  user: UserProfile;
}

export interface UserSettings {
  theme: 'dark' | 'light';
  defaultStorageProvider: ProviderType | null;
}

export interface StorageConnection {
  id: string;
  provider: ProviderType;
  connectionName: string;
  bucketName: string;
  endpoint: string;
  region: string;
  connectionStatus: ConnectionStatus;
  costProtectionMode: CostProtectionMode;
  dedicatedBucketConfirmed: boolean;
  lastInventoryAt: string | null;
  lastReconciledAt: string | null;
  createdAt: string;
}

export interface ConnectionTestResult {
  connectionId: string;
  reachable: boolean;
  message: string;
  inventoriedObjects: number;
  inventoriedBytes: number;
  costProtectionMode: CostProtectionMode;
}

export interface FolderItem {
  id: string;
  storageConnectionId: string;
  parentFolderId: string | null;
  folderName: string;
  prefixPath: string;
  trashed: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface FileItem {
  id: string;
  storageConnectionId: string;
  connectionName: string;
  provider: ProviderType;
  folderId: string | null;
  objectKey: string;
  fileName: string;
  contentType: string;
  fileSize: number;
  checksum: string | null;
  starred: boolean;
  trashed: boolean;
  lastModified: string;
  createdAt: string;
}

export interface TransferItem {
  id: string;
  sourceConnectionId: string;
  destinationConnectionId: string;
  sourceFileId: string | null;
  sourceObjectKey: string;
  destinationObjectKey: string;
  transferType: TransferType;
  status: TransferStatus;
  totalBytes: number;
  transferredBytes: number;
  errorMessage: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface UsageBudget {
  id: string;
  storageConnectionId: string;
  resourceType: ResourceType;
  requestClass: string;
  verifiedLimit: number;
  recordedUsage: number;
  providerReportedUsage: number | null;
  reservedUsage: number;
  safetyReserve: number;
  remainingSafeAllowance: number;
  verificationStatus: BudgetVerificationStatus;
  allowanceSource: string;
  verificationNotes: string | null;
  lastVerifiedAt: string | null;
}

export interface UsageEvent {
  id: string;
  storageConnectionId: string;
  operationType: string;
  resourceType: ResourceType;
  requestClass: string;
  quantity: number;
  operationId: string;
  status: 'ALLOWED' | 'BLOCKED' | 'SUCCEEDED' | 'FAILED';
  blockReason: string | null;
  timestamp: string;
}

export interface ConnectionUsageSummary {
  connectionId: string;
  connectionName: string;
  provider: ProviderType;
  bucketName: string;
  connectionStatus: string;
  costProtectionMode: CostProtectionMode;
  dedicatedBucketConfirmed: boolean;
  lastInventoryAt: string | null;
  lastReconciledAt: string | null;
  budgets: UsageBudget[];
}

export interface CostProtectionStatus {
  costProtectionEnabled: boolean;
  zeroOverageMode: boolean;
  unknownUsagePolicy: string;
  budgetExceededPolicy: string;
  staleThresholdSeconds: number;
  connections: ConnectionUsageSummary[];
  recentBlockedEvents: UsageEvent[];
}

export interface ApiErrorPayload {
  code: string;
  message: string;
  timestamp?: string;
  details?: Record<string, unknown>;
}

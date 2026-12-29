import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { CloudVaultApiError } from '../api/client';
import { BlockedOperationBanner } from '../components/BlockedOperationBanner';
import { CostProtectionPage } from '../pages/CostProtectionPage';
import { ConnectionsPage } from '../pages/ConnectionsPage';
import type { CostProtectionStatus, StorageConnection } from '../types/cloudvault';

describe('CloudVault Cost Protection UI', () => {
  it('displays explicit cost-protection block details and remaining safe allowance', () => {
    const err = new CloudVaultApiError(403, {
      code: 'COST_PROTECTION_BLOCKED',
      message: 'Operation blocked by strict cost protection: storage allowance exceeded.',
      details: {
        resourceType: 'STORAGE_BYTES',
        requestClass: 'STORAGE_TOTAL',
        remainingSafeAllowance: 1024 * 1024,
      },
    });

    render(<BlockedOperationBanner error={err} />);
    expect(screen.getByText('Operation Blocked by Strict Cost Protection')).toBeInTheDocument();
    expect(screen.getByText(/storage allowance exceeded/i)).toBeInTheDocument();
    expect(screen.getByText(/STORAGE_BYTES \(STORAGE_TOTAL\)/i)).toBeInTheDocument();
    expect(screen.getByText(/1\.00 MB/i)).toBeInTheDocument();
  });

  it('displays UNKNOWN instead of 0 when usage verification status is UNKNOWN', () => {
    const status: CostProtectionStatus = {
      costProtectionEnabled: true,
      zeroOverageMode: true,
      unknownUsagePolicy: 'BLOCK',
      budgetExceededPolicy: 'BLOCK',
      staleThresholdSeconds: 3600,
      recentBlockedEvents: [],
      connections: [
        {
          connectionId: 'conn-1',
          connectionName: 'Tigris Vault',
          provider: 'TIGRIS',
          bucketName: 'cloudvault-test-tigris',
          connectionStatus: 'CONNECTED',
          costProtectionMode: 'USAGE_UNKNOWN',
          dedicatedBucketConfirmed: true,
          lastInventoryAt: null,
          lastReconciledAt: null,
          budgets: [
            {
              id: 'b-1',
              storageConnectionId: 'conn-1',
              resourceType: 'STORAGE_BYTES',
              requestClass: 'STORAGE_TOTAL',
              verifiedLimit: 5 * 1024 * 1024 * 1024,
              recordedUsage: 0,
              providerReportedUsage: null,
              reservedUsage: 0,
              safetyReserve: 512 * 1024 * 1024,
              remainingSafeAllowance: 0,
              verificationStatus: 'UNKNOWN',
              allowanceSource: 'UNCONFIGURED',
              verificationNotes: null,
              lastVerifiedAt: null,
            },
          ],
        },
      ],
    };

    render(<CostProtectionPage status={status} onRefresh={vi.fn()} />);
    expect(screen.getByText(/ZERO OVERAGE MODE ENABLED/i)).toBeInTheDocument();
    expect(screen.getByText(/UNKNOWN \(Blocked\)/i)).toBeInTheDocument();
    expect(screen.getByText(/Free-tier storage is never unlimited/i)).toBeInTheDocument();
  });

  it('never displays provider secret keys on ConnectionsPage', () => {
    const connections: StorageConnection[] = [
      {
        id: 'c-b2',
        provider: 'BACKBLAZE_B2',
        connectionName: 'Primary B2',
        bucketName: 'c1test',
        endpoint: 'https://s3.us-east-005.backblazeb2.com',
        region: 'us-east-005',
        connectionStatus: 'CONNECTED',
        costProtectionMode: 'SAFE',
        dedicatedBucketConfirmed: true,
        lastInventoryAt: new Date().toISOString(),
        lastReconciledAt: new Date().toISOString(),
        createdAt: new Date().toISOString(),
      },
    ];

    render(<ConnectionsPage connections={connections} onRefresh={vi.fn()} />);
    expect(screen.getByText(/Primary B2/i)).toBeInTheDocument();
    expect(screen.getByText(/AES-256-GCM Encrypted \(Hidden\)/i)).toBeInTheDocument();
  });
});

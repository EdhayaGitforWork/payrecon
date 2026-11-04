import React from 'react';
import { LiveTransactionEvent } from '../types/recon';
import { Activity, Check, AlertOctagon, AlertTriangle } from 'lucide-react';

const mockStream: LiveTransactionEvent[] = [
  {
    eventId: 'evt-101',
    merchantId: 'MERCHANT_ACME_CORP',
    transactionReference: 'TXN-998234-US',
    amount: 1420.50,
    currency: 'USD',
    rail: 'VISA_BASE_II',
    status: 'RECONCILED',
    riskScore: 0.08,
    timestamp: '17:54:12'
  },
  {
    eventId: 'evt-102',
    merchantId: 'MERCHANT_TECH_HUB',
    transactionReference: 'TXN-110943-FED',
    amount: 54300.00,
    currency: 'USD',
    rail: 'FEDNOW',
    status: 'RECONCILED',
    riskScore: 0.14,
    timestamp: '17:54:18'
  },
  {
    eventId: 'evt-103',
    merchantId: 'MERCHANT_GLOBAL_RETAIL',
    transactionReference: 'TXN-773129-ACH',
    amount: 1250.00,
    currency: 'USD',
    rail: 'ACH_NACHA',
    status: 'MISMATCHED',
    riskScore: 0.35,
    timestamp: '17:54:23'
  },
  {
    eventId: 'evt-104',
    merchantId: 'MERCHANT_SUSPECT_STORE',
    transactionReference: 'TXN-001928-STP',
    amount: 9800.00,
    currency: 'USD',
    rail: 'STRIPE',
    status: 'FRAUD_FLAGGED',
    riskScore: 0.92,
    timestamp: '17:54:30'
  }
];

export const LiveFeed: React.FC = () => {
  return (
    <div style={{ background: '#ffffff', borderRadius: '12px', border: '1px solid #e2e8f0', padding: '20px' }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: '8px', marginBottom: '16px' }}>
        <Activity size={18} color="#0284c7" />
        <h3 style={{ margin: 0, fontSize: '16px', fontWeight: 600, color: '#0f172a' }}>Live Multi-Rail Stream</h3>
        <span style={{ fontSize: '11px', background: '#dcfce7', color: '#166534', padding: '2px 8px', borderRadius: '12px', fontWeight: 600 }}>
          WebSocket Live
        </span>
      </div>

      <div style={{ overflowX: 'auto' }}>
        <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left', fontSize: '13px' }}>
          <thead>
            <tr style={{ borderBottom: '2px solid #f1f5f9', color: '#64748b' }}>
              <th style={{ padding: '8px 12px' }}>Timestamp</th>
              <th style={{ padding: '8px 12px' }}>Txn Reference</th>
              <th style={{ padding: '8px 12px' }}>Merchant</th>
              <th style={{ padding: '8px 12px' }}>Rail</th>
              <th style={{ padding: '8px 12px' }}>Amount</th>
              <th style={{ padding: '8px 12px' }}>Fraud Score</th>
              <th style={{ padding: '8px 12px' }}>Status</th>
            </tr>
          </thead>
          <tbody>
            {mockStream.map((txn) => (
              <tr key={txn.eventId} style={{ borderBottom: '1px solid #f1f5f9' }}>
                <td style={{ padding: '10px 12px', color: '#64748b' }}>{txn.timestamp}</td>
                <td style={{ padding: '10px 12px', fontWeight: 600 }}>{txn.transactionReference}</td>
                <td style={{ padding: '10px 12px', color: '#334155' }}>{txn.merchantId}</td>
                <td style={{ padding: '10px 12px' }}>
                  <span style={{ background: '#f8fafc', border: '1px solid #e2e8f0', padding: '2px 6px', borderRadius: '4px', fontSize: '11px' }}>
                    {txn.rail}
                  </span>
                </td>
                <td style={{ padding: '10px 12px', fontWeight: 700 }}>
                  ${txn.amount.toLocaleString('en-US', { minimumFractionDigits: 2 })}
                </td>
                <td style={{ padding: '10px 12px' }}>
                  <span style={{
                    color: txn.riskScore > 0.8 ? '#dc2626' : txn.riskScore > 0.3 ? '#d97706' : '#16a34a',
                    fontWeight: 700
                  }}>
                    {(txn.riskScore * 100).toFixed(0)}%
                  </span>
                </td>
                <td style={{ padding: '10px 12px' }}>
                  <span style={{
                    padding: '3px 8px',
                    borderRadius: '12px',
                    fontSize: '11px',
                    fontWeight: 600,
                    background: txn.status === 'RECONCILED' ? '#dcfce7' : txn.status === 'MISMATCHED' ? '#fef3c7' : '#fee2e2',
                    color: txn.status === 'RECONCILED' ? '#166534' : txn.status === 'MISMATCHED' ? '#92400e' : '#991b1b',
                  }}>
                    {txn.status}
                  </span>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
};

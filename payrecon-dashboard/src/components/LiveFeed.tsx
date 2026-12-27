import React, { useEffect, useState } from 'react';
import { LiveTransactionEvent } from '../types/recon';
import { fetchRecentFeed, subscribeReconciliationStream } from '../api/payreconApi';
import { Activity } from 'lucide-react';

export const LiveFeed: React.FC = () => {
  const [events, setEvents] = useState<LiveTransactionEvent[]>([]);
  const [connected, setConnected] = useState(false);

  useEffect(() => {
    let active = true;

    fetchRecentFeed()
      .then((initial) => {
        if (active) setEvents(initial);
      })
      .catch(() => {
        if (active) setConnected(false);
      });

    const unsubscribe = subscribeReconciliationStream(
      (incoming) => {
        if (active) {
          setEvents((prev) => [incoming, ...prev].slice(0, 100));
        }
      },
      (isConnected) => {
        if (active) setConnected(isConnected);
      }
    );

    return () => {
      active = false;
      unsubscribe();
    };
  }, []);

  return (
    <div style={{ background: '#ffffff', borderRadius: '12px', border: '1px solid #e2e8f0', padding: '20px' }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: '8px', marginBottom: '16px' }}>
        <Activity size={18} color="#0284c7" />
        <h3 style={{ margin: 0, fontSize: '16px', fontWeight: 600, color: '#0f172a' }}>Live Multi-Rail Stream</h3>
        <span style={{
          fontSize: '11px',
          background: connected ? '#dcfce7' : '#fef3c7',
          color: connected ? '#166534' : '#92400e',
          padding: '2px 8px',
          borderRadius: '12px',
          fontWeight: 600
        }}>
          {connected ? 'SSE Stream Live' : 'Waiting for Matching Engine (port 8083)'}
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
            {events.length === 0 ? (
              <tr>
                <td colSpan={7} style={{ padding: '24px 12px', textAlign: 'center', color: '#94a3b8' }}>
                  No live reconciliation events yet. POST a webhook to /api/v1/ingest/webhook/stripe to stream live updates.
                </td>
              </tr>
            ) : (
              events.map((txn) => (
                <tr key={`${txn.eventId}-${txn.timestamp}`} style={{ borderBottom: '1px solid #f1f5f9' }}>
                  <td style={{ padding: '10px 12px', color: '#64748b' }}>{txn.timestamp}</td>
                  <td style={{ padding: '10px 12px', fontWeight: 600 }}>{txn.transactionReference}</td>
                  <td style={{ padding: '10px 12px', color: '#334155' }}>{txn.merchantId}</td>
                  <td style={{ padding: '10px 12px' }}>
                    <span style={{ background: '#f8fafc', border: '1px solid #e2e8f0', padding: '2px 6px', borderRadius: '4px', fontSize: '11px' }}>
                      {txn.rail}
                    </span>
                  </td>
                  <td style={{ padding: '10px 12px', fontWeight: 700 }}>
                    ${Number(txn.amount).toLocaleString('en-US', { minimumFractionDigits: 2 })}
                  </td>
                  <td style={{ padding: '10px 12px' }}>
                    <span style={{
                      color: txn.riskScore > 0.75 ? '#dc2626' : txn.riskScore > 0.3 ? '#d97706' : '#16a34a',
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
              ))
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
};

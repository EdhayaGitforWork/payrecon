import React from 'react';
import { useSelector, useDispatch } from 'react-redux';
import { RootState } from '../store';
import { selectCase, resolveCase, supervisorApprove } from '../store/caseSlice';
import { ShieldAlert, CheckCircle, AlertTriangle, UserCheck, Bot, FileText, ArrowRight } from 'lucide-react';

export const CaseReviewQueue: React.FC = () => {
  const dispatch = useDispatch();
  const { cases, selectedCaseId, activeFilter } = useSelector((state: RootState) => state.cases);
  const selectedCase = selectedCaseId ? cases[selectedCaseId] : null;

  const caseList = Object.values(cases).filter((c) => {
    if (activeFilter === 'ALL') return true;
    return c.status === activeFilter;
  });

  return (
    <div style={{ display: 'grid', gridTemplateColumns: '380px 1fr', gap: '24px', height: '100%' }}>
      {/* Case List Sidebar */}
      <div style={{ background: '#ffffff', borderRadius: '12px', border: '1px solid #e2e8f0', display: 'flex', flexDirection: 'column' }}>
        <div style={{ padding: '16px 20px', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <h3 style={{ margin: 0, fontSize: '16px', fontWeight: 600, color: '#0f172a' }}>Exception Queue</h3>
          <span style={{ background: '#f1f5f9', color: '#475569', fontSize: '12px', padding: '2px 8px', borderRadius: '12px', fontWeight: 600 }}>
            {caseList.length} Active
          </span>
        </div>

        <div style={{ overflowY: 'auto', flex: 1, padding: '12px' }}>
          {caseList.map((c) => {
            const isSelected = c.caseId === selectedCaseId;
            return (
              <div
                key={c.caseId}
                onClick={() => dispatch(selectCase(c.caseId))}
                style={{
                  padding: '14px',
                  borderRadius: '8px',
                  marginBottom: '8px',
                  cursor: 'pointer',
                  border: isSelected ? '2px solid #0284c7' : '1px solid #f1f5f9',
                  background: isSelected ? '#f0f9ff' : '#ffffff',
                  transition: 'all 0.15s ease'
                }}
              >
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '6px' }}>
                  <span style={{ fontWeight: 600, fontSize: '14px', color: '#0f172a' }}>{c.caseId}</span>
                  <span style={{
                    fontSize: '11px',
                    fontWeight: 600,
                    padding: '2px 6px',
                    borderRadius: '4px',
                    background: c.status === 'RESOLVED' ? '#dcfce7' : c.status === 'UNDER_REVIEW' ? '#fef3c7' : '#fee2e2',
                    color: c.status === 'RESOLVED' ? '#166534' : c.status === 'UNDER_REVIEW' ? '#92400e' : '#991b1b',
                  }}>
                    {c.status}
                  </span>
                </div>
                <div style={{ fontSize: '13px', color: '#64748b', marginBottom: '6px' }}>{c.merchantId}</div>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <span style={{ fontSize: '13px', fontWeight: 700, color: '#dc2626' }}>
                    -${c.varianceAmount.toFixed(2)} Break
                  </span>
                  {c.aiRecommendation && (
                    <span style={{ fontSize: '11px', color: '#0284c7', display: 'flex', alignItems: 'center', gap: '4px' }}>
                      <Bot size={14} /> {(c.aiRecommendation.confidenceScore * 100).toFixed(0)}% Conf
                    </span>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      </div>

      {/* Detail & AI Copilot Panel */}
      {selectedCase ? (
        <div style={{ background: '#ffffff', borderRadius: '12px', border: '1px solid #e2e8f0', padding: '24px', overflowY: 'auto' }}>
          {/* Header */}
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', borderBottom: '1px solid #e2e8f0', paddingBottom: '16px' }}>
            <div>
              <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                <h2 style={{ margin: 0, fontSize: '20px', fontWeight: 700, color: '#0f172a' }}>{selectedCase.caseId}</h2>
                <span style={{ background: '#e0f2fe', color: '#0369a1', fontSize: '12px', padding: '2px 8px', borderRadius: '6px', fontWeight: 600 }}>
                  {selectedCase.transactionReference}
                </span>
              </div>
              <p style={{ margin: '4px 0 0 0', color: '#64748b', fontSize: '14px' }}>
                Merchant: <strong>{selectedCase.merchantId}</strong>
              </p>
            </div>

            <div style={{ textAlign: 'right' }}>
              <div style={{ fontSize: '12px', color: '#64748b' }}>Discrepancy Amount</div>
              <div style={{ fontSize: '22px', fontWeight: 800, color: '#dc2626' }}>
                ${selectedCase.varianceAmount.toFixed(2)}
              </div>
            </div>
          </div>

          {/* AI Recommendation Card */}
          {selectedCase.aiRecommendation && (
            <div style={{
              margin: '20px 0',
              padding: '20px',
              borderRadius: '10px',
              background: '#f8fafc',
              border: '1px solid #cbd5e1'
            }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '12px' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '8px', color: '#0369a1', fontWeight: 700 }}>
                  <Bot size={20} />
                  <span>Spring AI Triage Copilot Recommendation</span>
                </div>
                <div style={{
                  padding: '4px 10px',
                  borderRadius: '20px',
                  fontSize: '12px',
                  fontWeight: 700,
                  background: selectedCase.aiRecommendation.confidenceScore >= 0.75 ? '#dcfce7' : '#fee2e2',
                  color: selectedCase.aiRecommendation.confidenceScore >= 0.75 ? '#166534' : '#991b1b',
                  display: 'flex',
                  alignItems: 'center',
                  gap: '6px'
                }}>
                  Confidence: {(selectedCase.aiRecommendation.confidenceScore * 100).toFixed(0)}%
                </div>
              </div>

              <div style={{ fontSize: '14px', color: '#334155', lineHeight: '1.6', marginBottom: '16px' }}>
                <strong>Recommendation:</strong> {selectedCase.aiRecommendation.action.replace(/_/g, ' ')}
                <p style={{ margin: '6px 0 0 0' }}>{selectedCase.aiRecommendation.rationale}</p>
              </div>

              {/* Citations from pgvector and Tool Calling */}
              <div>
                <div style={{ fontSize: '12px', fontWeight: 600, color: '#475569', marginBottom: '6px', display: 'flex', alignItems: 'center', gap: '6px' }}>
                  <FileText size={14} /> Evidence Citations (RAG &amp; @Tool Lookups):
                </div>
                <ul style={{ margin: 0, paddingLeft: '20px', fontSize: '13px', color: '#64748b' }}>
                  {selectedCase.aiRecommendation.evidenceCitations.map((cite, i) => (
                    <li key={i} style={{ marginBottom: '4px' }}>{cite}</li>
                  ))}
                </ul>
              </div>
            </div>
          )}

          {/* Actions & Maker-Checker Buttons */}
          <div style={{ display: 'flex', gap: '12px', marginTop: '24px' }}>
            {selectedCase.status !== 'RESOLVED' && selectedCase.status !== 'PENDING_SUPERVISOR_APPROVAL' && (
              <button
                onClick={() => dispatch(resolveCase({ caseId: selectedCase.caseId, approvedBy: 'analyst_current' }))}
                style={{
                  padding: '10px 18px',
                  background: '#0284c7',
                  color: '#ffffff',
                  border: 'none',
                  borderRadius: '6px',
                  fontWeight: 600,
                  cursor: 'pointer',
                  display: 'flex',
                  alignItems: 'center',
                  gap: '8px'
                }}
              >
                <CheckCircle size={16} /> Accept AI Recommendation &amp; Adjust
              </button>
            )}

            {selectedCase.status === 'PENDING_SUPERVISOR_APPROVAL' && (
              <button
                onClick={() => dispatch(supervisorApprove({ caseId: selectedCase.caseId, supervisorId: 'supervisor_mgmt' }))}
                style={{
                  padding: '10px 18px',
                  background: '#16a34a',
                  color: '#ffffff',
                  border: 'none',
                  borderRadius: '6px',
                  fontWeight: 600,
                  cursor: 'pointer',
                  display: 'flex',
                  alignItems: 'center',
                  gap: '8px'
                }}
              >
                <UserCheck size={16} /> Four-Eyes Approval (Supervisor Sign-off)
              </button>
            )}
          </div>
        </div>
      ) : (
        <div style={{ display: 'flex', justifyContent: 'center', alignItems: 'center', color: '#94a3b8' }}>
          Select a case to inspect AI triage recommendations
        </div>
      )}
    </div>
  );
};

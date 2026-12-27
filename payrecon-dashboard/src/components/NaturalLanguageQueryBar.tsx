import React, { useState } from 'react';
import { useDispatch, useSelector } from 'react-redux';
import { AppDispatch, RootState } from '../store';
import { loadCases, searchCasesNlq } from '../store/caseSlice';
import { Search, Sparkles, X } from 'lucide-react';

export const NaturalLanguageQueryBar: React.FC = () => {
  const dispatch = useDispatch<AppDispatch>();
  const { lastNlqSummary, loading } = useSelector((state: RootState) => state.cases);
  const [query, setQuery] = useState('');

  const handleSearch = (e: React.FormEvent) => {
    e.preventDefault();
    if (!query.trim()) return;
    dispatch(searchCasesNlq(query.trim()));
  };

  const handleReset = () => {
    setQuery('');
    dispatch(loadCases());
  };

  return (
    <div style={{ background: '#ffffff', borderRadius: '12px', border: '1px solid #e2e8f0', padding: '16px 20px', marginBottom: '24px' }}>
      <form onSubmit={handleSearch} style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
        <Sparkles size={20} color="#7c3aed" />
        <input
          type="text"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Ask PayRecon Copilot (e.g. 'Show flagged breaks for MERCHANT_ACME_CORP')..."
          style={{
            flex: 1,
            border: 'none',
            outline: 'none',
            fontSize: '14px',
            color: '#1e293b'
          }}
        />
        {query && (
          <button
            type="button"
            onClick={handleReset}
            style={{
              background: '#f1f5f9',
              color: '#475569',
              border: 'none',
              borderRadius: '6px',
              padding: '8px 10px',
              cursor: 'pointer',
              display: 'flex',
              alignItems: 'center',
            }}
          >
            <X size={14} />
          </button>
        )}
        <button
          type="submit"
          disabled={loading}
          style={{
            background: '#7c3aed',
            color: '#ffffff',
            border: 'none',
            borderRadius: '6px',
            padding: '8px 14px',
            display: 'flex',
            alignItems: 'center',
            gap: '6px',
            cursor: 'pointer',
            fontSize: '13px',
            fontWeight: 600
          }}
        >
          <Search size={14} /> {loading ? 'Searching...' : 'Run Query'}
        </button>
      </form>

      {lastNlqSummary && (
        <div style={{ marginTop: '10px', fontSize: '12px', color: '#6d28d9', background: '#f5f3ff', padding: '6px 12px', borderRadius: '6px' }}>
          <strong>POST /api/v1/cases/query:</strong> {lastNlqSummary}
        </div>
      )}
    </div>
  );
};

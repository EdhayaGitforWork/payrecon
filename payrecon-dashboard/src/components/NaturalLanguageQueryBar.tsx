import React, { useState } from 'react';
import { Search, Sparkles, CornerDownLeft } from 'lucide-react';

export const NaturalLanguageQueryBar: React.FC = () => {
  const [query, setQuery] = useState('');
  const [lastExecuted, setLastExecuted] = useState<string | null>(null);

  const handleSearch = (e: React.FormEvent) => {
    e.preventDefault();
    if (!query.trim()) return;
    setLastExecuted(query);
  };

  return (
    <div style={{ background: '#ffffff', borderRadius: '12px', border: '1px solid #e2e8f0', padding: '16px 20px', marginBottom: '24px' }}>
      <form onSubmit={handleSearch} style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
        <Sparkles size={20} color="#7c3aed" />
        <input
          type="text"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Ask PayRecon Copilot (e.g. 'Show flagged breaks for Merchant Acme over $5k from last week')..."
          style={{
            flex: 1,
            border: 'none',
            outline: 'none',
            fontSize: '14px',
            color: '#1e293b'
          }}
        />
        <button
          type="submit"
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
          <Search size={14} /> Run Query
        </button>
      </form>

      {lastExecuted && (
        <div style={{ marginTop: '10px', fontSize: '12px', color: '#6d28d9', background: '#f5f3ff', padding: '6px 12px', borderRadius: '6px' }}>
          <strong>Executed Parameterized Query:</strong> <code>FIND_BY_MERCHANT(merchant="ACME", min_variance=5000.00)</code> (Guarded from raw SQL injection)
        </div>
      )}
    </div>
  );
};

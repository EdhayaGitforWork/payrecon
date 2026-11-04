import React, { useState } from 'react';
import { Provider } from 'react-redux';
import { store } from './store';
import { LiveFeed } from './components/LiveFeed';
import { CaseReviewQueue } from './components/CaseReviewQueue';
import { NaturalLanguageQueryBar } from './components/NaturalLanguageQueryBar';
import { Layers, Activity, AlertTriangle, ShieldCheck } from 'lucide-react';

export const DashboardContent: React.FC = () => {
  const [activeTab, setActiveTab] = useState<'CASES' | 'FEED'>('CASES');

  return (
    <div style={{ minHeight: '100vh', background: '#f8fafc', fontFamily: 'system-ui, -apple-system, sans-serif' }}>
      {/* Top Header */}
      <header style={{ background: '#0a192f', borderBottom: '1px solid #1e293b', padding: '16px 32px', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
          <div style={{ background: '#0284c7', color: '#ffffff', padding: '6px 10px', borderRadius: '8px', fontWeight: 800, fontSize: '18px' }}>
            PR
          </div>
          <div>
            <h1 style={{ margin: 0, fontSize: '18px', fontWeight: 700, color: '#f8fafc' }}>
              PayRecon Platform
            </h1>
            <div style={{ fontSize: '12px', color: '#94a3b8' }}>
              Capital One B2B Real-Time Payment Reconciliation &amp; Fraud Monitoring
            </div>
          </div>
        </div>

        <div style={{ display: 'flex', gap: '8px' }}>
          <button
            onClick={() => setActiveTab('CASES')}
            style={{
              padding: '8px 14px',
              borderRadius: '6px',
              border: 'none',
              background: activeTab === 'CASES' ? '#0284c7' : 'transparent',
              color: '#ffffff',
              cursor: 'pointer',
              fontWeight: 600,
              fontSize: '13px',
              display: 'flex',
              alignItems: 'center',
              gap: '6px'
            }}
          >
            <AlertTriangle size={15} /> Exceptions &amp; AI Triage
          </button>
          <button
            onClick={() => setActiveTab('FEED')}
            style={{
              padding: '8px 14px',
              borderRadius: '6px',
              border: 'none',
              background: activeTab === 'FEED' ? '#0284c7' : 'transparent',
              color: '#ffffff',
              cursor: 'pointer',
              fontWeight: 600,
              fontSize: '13px',
              display: 'flex',
              alignItems: 'center',
              gap: '6px'
            }}
          >
            <Activity size={15} /> Live Settlement Feed
          </button>
        </div>
      </header>

      {/* Main Container */}
      <main style={{ maxWidth: '1440px', margin: '0 auto', padding: '24px 32px' }}>
        <NaturalLanguageQueryBar />

        {activeTab === 'CASES' ? (
          <CaseReviewQueue />
        ) : (
          <LiveFeed />
        )}
      </main>
    </div>
  );
};

export default function App() {
  return (
    <Provider store={store}>
      <DashboardContent />
    </Provider>
  );
}

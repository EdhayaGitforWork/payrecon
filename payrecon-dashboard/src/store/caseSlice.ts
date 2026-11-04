import { createSlice, PayloadAction } from '@reduxjs/toolkit';
import { ReconciliationCase, CaseRecommendation } from '../types/recon';

interface CaseState {
  cases: Record<string, ReconciliationCase>;
  selectedCaseId: string | null;
  activeFilter: 'ALL' | 'FLAGGED' | 'UNDER_REVIEW' | 'RESOLVED';
}

const initialCases: Record<string, ReconciliationCase> = {
  'CASE-8492': {
    caseId: 'CASE-8492',
    merchantId: 'MERCHANT_ACME_CORP',
    transactionReference: 'TXN-998234-US',
    varianceAmount: 2.50,
    status: 'AUTO_TRIAGED',
    aiRecommendation: {
      caseId: 'CASE-8492',
      action: 'AUTO_RESOLVE_FEE_WAIVER',
      suggestedAdjustmentAmount: 2.50,
      confidenceScore: 0.94,
      rationale: 'Discrepancy matches contract tier interchange fee adjustment for Visa cross-border billing.',
      evidenceCitations: [
        'Contract clause 4.2: Tier-1 interchange margin discount applied at settlement window',
        'Ledger Entry #4010 credited pending fee waiver balance'
      ],
      requiresSupervisorApproval: false,
    },
    createdAt: new Date().toISOString(),
  },
  'CASE-9104': {
    caseId: 'CASE-9104',
    merchantId: 'MERCHANT_GLOBAL_RETAIL',
    transactionReference: 'TXN-773129-ACH',
    varianceAmount: 1250.00,
    status: 'UNDER_REVIEW',
    aiRecommendation: {
      caseId: 'CASE-9104',
      action: 'ESCALATE_TO_ANALYST',
      suggestedAdjustmentAmount: 1250.00,
      confidenceScore: 0.62,
      rationale: 'Settlement record missing corresponding ACH clearing leg. Possible duplicate batch posting.',
      evidenceCitations: [
        'NACHA file batch #882 lacks confirmation code pacs.008',
        'Variance exceeds automated threshold ($50.00)'
      ],
      requiresSupervisorApproval: true,
    },
    assignedAnalyst: 'analyst_sarah_c',
    createdAt: new Date().toISOString(),
  }
};

const initialState: CaseState = {
  cases: initialCases,
  selectedCaseId: 'CASE-8492',
  activeFilter: 'ALL',
};

export const caseSlice = createSlice({
  name: 'cases',
  initialState,
  reducers: {
    selectCase: (state, action: PayloadAction<string>) => {
      state.selectedCaseId = action.payload;
    },
    setFilter: (state, action: PayloadAction<CaseState['activeFilter']>) => {
      state.activeFilter = action.payload;
    },
    // Enforce valid state machine transitions
    assignAnalyst: (state, action: PayloadAction<{ caseId: string; analystId: string }>) => {
      const c = state.cases[action.payload.caseId];
      if (c && (c.status === 'FLAGGED' || c.status === 'AUTO_TRIAGED')) {
        c.status = 'UNDER_REVIEW';
        c.assignedAnalyst = action.payload.analystId;
      }
    },
    resolveCase: (state, action: PayloadAction<{ caseId: string; approvedBy: string }>) => {
      const c = state.cases[action.payload.caseId];
      if (!c) return;

      // SOX 404 Four-Eyes check: If > $50, cannot resolve without supervisor
      if (c.varianceAmount > 50 && c.status !== 'PENDING_SUPERVISOR_APPROVAL') {
        c.status = 'PENDING_SUPERVISOR_APPROVAL';
        return;
      }

      c.status = 'RESOLVED';
      c.resolvedAt = new Date().toISOString();
    },
    supervisorApprove: (state, action: PayloadAction<{ caseId: string; supervisorId: string }>) => {
      const c = state.cases[action.payload.caseId];
      if (c && c.status === 'PENDING_SUPERVISOR_APPROVAL') {
        c.status = 'RESOLVED';
        c.resolvedAt = new Date().toISOString();
      }
    }
  },
});

export const { selectCase, setFilter, assignAnalyst, resolveCase, supervisorApprove } = caseSlice.actions;
export default caseSlice.reducer;

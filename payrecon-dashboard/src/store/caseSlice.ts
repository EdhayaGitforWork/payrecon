import { createAsyncThunk, createSlice, PayloadAction } from '@reduxjs/toolkit';
import { ReconciliationCase } from '../types/recon';
import {
  approveCaseApi,
  fetchCases,
  queryCasesNaturalLanguage,
  resolveCaseApi,
} from '../api/payreconApi';

interface CaseState {
  cases: Record<string, ReconciliationCase>;
  selectedCaseId: string | null;
  activeFilter: 'ALL' | 'FLAGGED' | 'UNDER_REVIEW' | 'PENDING_SUPERVISOR_APPROVAL' | 'RESOLVED';
  loading: boolean;
  error: string | null;
  connectedToBackend: boolean;
  lastNlqSummary: string | null;
}

const initialState: CaseState = {
  cases: {},
  selectedCaseId: null,
  activeFilter: 'ALL',
  loading: false,
  error: null,
  connectedToBackend: false,
  lastNlqSummary: null,
};

export const loadCases = createAsyncThunk(
  'cases/loadCases',
  async (status?: string) => fetchCases(status)
);

export const searchCasesNlq = createAsyncThunk(
  'cases/searchCasesNlq',
  async (question: string) => queryCasesNaturalLanguage(question)
);

export const resolveCaseAsync = createAsyncThunk(
  'cases/resolveCaseAsync',
  async ({ caseId, approvedBy }: { caseId: string; approvedBy: string }) =>
    resolveCaseApi(caseId, approvedBy)
);

export const supervisorApproveAsync = createAsyncThunk(
  'cases/supervisorApproveAsync',
  async ({ caseId, supervisorId }: { caseId: string; supervisorId: string }) =>
    approveCaseApi(caseId, supervisorId)
);

function indexById(list: ReconciliationCase[]): Record<string, ReconciliationCase> {
  const map: Record<string, ReconciliationCase> = {};
  for (const item of list) {
    map[item.caseId] = item;
  }
  return map;
}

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
    // Explicit state machine transitions enforced at store level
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
    },
  },
  extraReducers: (builder) => {
    builder
      .addCase(loadCases.pending, (state) => {
        state.loading = true;
        state.error = null;
      })
      .addCase(loadCases.fulfilled, (state, action) => {
        state.loading = false;
        state.connectedToBackend = true;
        state.cases = indexById(action.payload);
        if (!state.selectedCaseId && action.payload.length > 0) {
          state.selectedCaseId = action.payload[0].caseId;
        }
      })
      .addCase(loadCases.rejected, (state, action) => {
        state.loading = false;
        state.connectedToBackend = false;
        state.error = action.error.message ?? 'Unable to reach Case Management API (port 8085)';
      })
      .addCase(searchCasesNlq.pending, (state) => {
        state.loading = true;
        state.error = null;
      })
      .addCase(searchCasesNlq.fulfilled, (state, action) => {
        state.loading = false;
        state.connectedToBackend = true;
        state.cases = indexById(action.payload.results);
        state.selectedCaseId = action.payload.results[0]?.caseId ?? null;
        state.lastNlqSummary = `Returned ${action.payload.count} matching case(s) for "${action.payload.question}" via parameterized query template`;
      })
      .addCase(searchCasesNlq.rejected, (state, action) => {
        state.loading = false;
        state.error = action.error.message ?? 'Natural language query failed';
      })
      .addCase(resolveCaseAsync.fulfilled, (state, action) => {
        state.cases[action.payload.caseId] = action.payload;
      })
      .addCase(supervisorApproveAsync.fulfilled, (state, action) => {
        state.cases[action.payload.caseId] = action.payload;
      });
  },
});

export const { selectCase, setFilter, assignAnalyst, resolveCase, supervisorApprove } = caseSlice.actions;
export default caseSlice.reducer;

export type PaymentRail =
  | 'STRIPE'
  | 'ADYEN'
  | 'VISA_BASE_II'
  | 'MASTERCARD_IPM'
  | 'ACH_NACHA'
  | 'FEDNOW'
  | 'TCH_RTP';

export type CaseStatus =
  | 'FLAGGED'
  | 'AUTO_TRIAGED'
  | 'UNDER_REVIEW'
  | 'PENDING_SUPERVISOR_APPROVAL'
  | 'RESOLVED';

export type ResolutionAction =
  | 'AUTO_RESOLVE_FEE_WAIVER'
  | 'AUTO_RESOLVE_TIMING_DELAY'
  | 'ESCALATE_TO_ANALYST'
  | 'FLAG_DUPLICATE_CHARGEBACK'
  | 'HOLD_FOR_INVESTIGATION';

export interface CaseRecommendation {
  caseId: string;
  action: ResolutionAction;
  suggestedAdjustmentAmount: number;
  confidenceScore: number;
  rationale: string;
  evidenceCitations: string[];
  requiresSupervisorApproval: boolean;
}

export interface ReconciliationCase {
  caseId: string;
  merchantId: string;
  transactionReference: string;
  varianceAmount: number;
  status: CaseStatus;
  aiRecommendation?: CaseRecommendation;
  assignedAnalyst?: string;
  createdAt: string;
  resolvedAt?: string;
}

export interface LiveTransactionEvent {
  eventId: string;
  merchantId: string;
  transactionReference: string;
  amount: number;
  currency: string;
  rail: PaymentRail;
  status: 'INGESTED' | 'RECONCILED' | 'MISMATCHED' | 'FRAUD_FLAGGED';
  riskScore: number;
  timestamp: string;
}
